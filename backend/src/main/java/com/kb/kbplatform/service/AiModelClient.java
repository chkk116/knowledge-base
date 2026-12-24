/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.service;

import com.kb.kbplatform.domain.AiModel;
import com.kb.kbplatform.domain.AiUsageLog;
import com.kb.kbplatform.domain.UserAiModel;
import com.kb.kbplatform.repository.AiModelRepository;
import com.kb.kbplatform.repository.AiUsageLogRepository;
import com.kb.kbplatform.repository.UserAiModelRepository;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * 统一多模型调用层（零依赖，不引 Spring AI）。
 *
 * OpenAI / 阿里 DashScope(百炼) / DeepSeek / 智谱 都实现了 OpenAI 兼容的 POST /chat/completions，
 * 差异仅在 base-url 与模型名，因此这里把配置行翻译成同一份请求体，各平台天然通用。
 *
 * - 选模型：优先用户这次指定的 modelId；否则取管理员设的「默认模型」；再否则取排序最前的启用项；
 * - 降级：任一模型 429/5xx/网络抖动/Key 失效时自动换下一个可用模型，全失败才返回友好提示；
 * - 缓存：RestClient 按配置行缓存，管理员保存/删除/启停后调用 invalidate() 失效。
 */
@Service
public class AiModelClient {

    private static final Logger log = LoggerFactory.getLogger(AiModelClient.class);

    private final AiModelRepository repo;
    private final UserAiModelRepository userModelRepo;
    private final AiKeyCipher cipher;
    private final AiUsageLogRepository usageRepo;
    private final Map<Long, RestClient> clients = new ConcurrentHashMap<>();
    /** 流式解析 SSE 用（RestClient 不支持逐块读取，单独走 java.net.http）；项目是 Jackson 3（tools.jackson） */
    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();
    /** 首 token 看门狗：服务端接了连接却一个 token 都不吐时，靠它到点关流把阻塞读打断 */
    private static final java.util.concurrent.ScheduledExecutorService FIRST_TOKEN_WATCHDOG =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "ai-first-token-watchdog");
                t.setDaemon(true);
                return t;
            });

    /** 首 token 等待上限（秒），可用 kb.ai.first-token-timeout-sec 覆盖 */
    @org.springframework.beans.factory.annotation.Value("${kb.ai.first-token-timeout-sec:90}")
    private long firstTokenTimeoutSec = 90;

    /** 单次流式调用整体时长上限（秒），可用 kb.ai.stream-timeout-sec 覆盖。
     *  之前只有 600s 的 HTTP 请求超时：模型限流/卡顿但偶尔吐字时，请求会一直挂着，
     *  前端 60s 先超时、后端还在占线程（12-19 走查「KB 限流 + 60 秒客户端超时」）。 */
    @org.springframework.beans.factory.annotation.Value("${kb.ai.stream-timeout-sec:120}")
    private long streamTimeoutSec = 120;

    /**
     * 模型失败冷却（modelId → 冷却截止毫秒）。
     * 线上曾出现三个候选模型全挂却每次问答都要白撞一遍：deepseek/mimo 欠费（402）、
     * glm 免费额度限流（429）。402/401 这种「不改配置就不会好」的失败没必要每次都试，
     * 冷却期内直接跳过，用户等待时间从「撞三次墙」降到一次直连可用模型。
     * 429 只做一次短退避重试（限流通常是瞬时并发），不长期冷却。
     */
    private final Map<Long, Long> modelCooldownUntil = new ConcurrentHashMap<>();
    /** 402 欠费 / 401 鉴权失败：10 分钟内不再尝试（充值或换 Key 后管理员「测试连接」可立即绕过） */
    private static final long DEAD_MODEL_COOLDOWN_MS = 10 * 60_000L;
    /** 429 限流的单次重试等待 */
    private static final long RATE_LIMIT_RETRY_MS = 1_200L;

    /**
     * 每个模型最近一次调用的失败结果（状态码 + 时间）。
     * 只用于 /ai/status 判断「额度是不是全用光了」：429 不进冷却（等一会儿可能就好了），
     * 但连续失败也说明当下不可用，所以另记一份，10 分钟内有效，成功即清除。
     */
    private record FailInfo(int status, long at) {}
    private final Map<Long, FailInfo> modelLastFail = new ConcurrentHashMap<>();
    private static final long FAIL_MEMORY_MS = 10 * 60_000L;

    /**
     * /ai/status 的结果缓存 10 秒。
     * 这个接口不调模型、不耗额度，但它每次都要查一遍模型表；前端已经不做轮询了，
     * 这里再兜一层，防止有人反复刷接口把库压住（10 秒内的重复请求直接返回同一份快照）。
     */
    private volatile Map<String, Object> statusCache;
    private volatile long statusCacheAt = 0;
    private static final long STATUS_CACHE_MS = 10_000L;

    private final java.net.http.HttpClient streamingHttp = java.net.http.HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public AiModelClient(AiModelRepository repo, UserAiModelRepository userModelRepo,
                         AiKeyCipher cipher, AiUsageLogRepository usageRepo) {
        this.repo = repo;
        this.userModelRepo = userModelRepo;
        this.cipher = cipher;
        this.usageRepo = usageRepo;
    }

    /** 流式回调：每收到一段增量调用一次；reasoning 为思考过程（无则 null） */
    public interface StreamSink {
        void accept(String delta, String reasoning) throws Exception;
    }

    /** 用户端可选模型（不含 Key，供对话页下拉使用）：系统模型 + 当前用户自己的模型 */
    public List<Map<String, Object>> publicModels() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AiModel m : repo.findByEnabledTrueOrderBySortOrderAscIdAsc()) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", m.getId());
            r.put("provider", m.getProvider());
            r.put("name", m.getName());
            r.put("model", m.getModel());
            r.put("isDefault", m.isDefaultModel());
            // 前端要按窗口大小决定带多少历史、画用量环
            r.put("contextWindow", m.getContextWindow());
            r.put("scope", "system");
            out.add(r);
        }
        return out;
    }

    /** 系统模型 + 当前用户私有模型（scope=user），供对话页下拉区分来源 */
    public List<Map<String, Object>> publicModels(Long userId) {
        List<Map<String, Object>> out = publicModels();
        if (userId != null) {
            for (UserAiModel um : userModelRepo.findByUserIdAndEnabledTrueOrderBySortOrderAscIdAsc(userId)) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("id", um.getId());
                r.put("provider", um.getProvider());
                r.put("name", um.getName());
                r.put("model", um.getModel());
                r.put("isDefault", false);
                r.put("contextWindow", um.getContextWindow());
                r.put("scope", "user");
                out.add(r);
            }
        }
        return out;
    }

    /** 是否至少配置了一个可用模型（RagService 据此判断 AI 是否可用） */
    public boolean hasAvailable() {
        // 用户私有模型也算可用：只配了私有模型时不能把 AI 判成不可用
        return !repo.findByEnabledTrueOrderBySortOrderAscIdAsc().isEmpty()
                || userModelRepo.countByEnabledTrue() > 0;
    }

    /**
     * 给前端做「额度耗尽」横幅用的实时状态（不消耗任何模型额度，纯读内存 + 一次模型列表查询）。
     *
     * reason：
     *  - NO_MODEL   一个可用的对话模型都没配
     *  - QUOTA      配了模型，但全部处于失败冷却（402 余额不足 / 401 密钥失效）——重试无用，得找管理员
     *  - RATE_LIMIT 部分模型在冷却、其余可用，说明是限流，等一会儿可能恢复
     *  - OK         正常
     * 只有 QUOTA 会让前端显示「额度耗尽」的红色横幅；RATE_LIMIT 只做温和提示。
     */
    public Map<String, Object> status() {
        long now0 = System.currentTimeMillis();
        Map<String, Object> cached = statusCache;
        if (cached != null && now0 - statusCacheAt < STATUS_CACHE_MS) return cached;

        List<AiModel> chat = repo.findByEnabledTrueOrderBySortOrderAscIdAsc().stream()
                .filter(m -> m.getKind() == null || "CHAT".equalsIgnoreCase(m.getKind()))
                .toList();
        Map<String, Object> out = new LinkedHashMap<>();
        long now = System.currentTimeMillis();
        if (chat.isEmpty()) {
            out.put("available", false);
            out.put("reason", "NO_MODEL");
            out.put("total", 0);
            out.put("cooling", 0);
            statusCache = out;
            statusCacheAt = now;
            return out;
        }
        int cooling = 0, usable = 0;
        boolean anyDead = false;
        long until = 0;
        for (AiModel m : chat) {
            Long cd = modelCooldownUntil.get(m.getId());
            boolean coolingNow = cd != null && cd > now;
            if (coolingNow) {
                cooling++;
                if (cd > until) until = cd;
            }
            FailInfo fi = modelLastFail.get(m.getId());
            boolean failedFresh = fi != null && now - fi.at() < FAIL_MEMORY_MS;
            // 402/401/403 是「不改配置不会自愈」的失败，决定横幅要不要说「额度耗尽」
            if (failedFresh && (fi.status() == 402 || fi.status() == 401 || fi.status() == 403)) anyDead = true;
            // 只有「明确不可用」的失败才把模型排除出可用集合：
            // -1 是网络抖动/首包超时一类的偶发，记着只是为了排查，不能因此让唯一的模型
            // 在 10 分钟里都被当成不可用（那会让整个 /ai/status 谎报没有可用模型）
            boolean hardFail = failedFresh
                    && (fi.status() == 402 || fi.status() == 401 || fi.status() == 403 || fi.status() == 429);
            if (!coolingNow && !hardFail) usable++;
        }
        String reason;
        if (usable > 0) reason = "OK";
        else if (anyDead) reason = "QUOTA";
        else reason = "RATE_LIMIT";   // 全都刚失败过，但没有一个报欠费/鉴权 → 当成限流
        out.put("available", usable > 0);
        out.put("reason", reason);
        out.put("total", chat.size());
        out.put("cooling", cooling);
        out.put("usable", usable);
        // 剩余冷却毫秒：前端可以用它显示「约 N 分钟后自动恢复」，0 表示没有冷却
        out.put("cooldownMs", until > now ? until - now : 0);
        statusCache = out;
        statusCacheAt = now;
        return out;
    }

    /**
     * 预告本次请求将优先使用的模型显示名（人设文案用，如「底层由 XX 驱动」）。
     * 若调用时降级到了其他模型，以回答下方展示的实际模型 meta 为准。
     */
    public String resolveModelLabel(Long modelId) {
        List<AiModel> chain = candidates(modelId);
        if (chain.isEmpty()) return "";
        AiModel m = chain.get(0);
        return m.getName() != null && !m.getName().isBlank() ? m.getName() : m.getModel();
    }

    /** 管理员保存/删除/启停/换 Key 后调用，丢弃旧 RestClient（内含旧 Key） */
    public void invalidate() {
        clients.clear();
    }

    /**
     * 对话：按请求优先使用指定模型，失败自动降级。
     * @param modelId 本次要用的模型配置 id；null = 用默认
     */
    public AiChatResult chat(Long modelId, List<Map<String, Object>> messages) {
        return chat(modelId, null, null, messages);
    }

    /** 带用户私有模型：userModelId 命中时优先使用该用户模型，失败再降级到系统模型 */
    public AiChatResult chat(Long modelId, Long userModelId, Long userId, List<Map<String, Object>> messages) {
        return chatChain(candidates(modelId, userModelId, userId), messages, "chat");
    }

    /** 流式版 chat：同样沿降级链尝试，但把增量实时回调给 sink */
    public AiChatResult chatStream(Long modelId, List<Map<String, Object>> messages, StreamSink sink) {
        return chatStream(modelId, null, null, messages, sink);
    }

    /** 带用户私有模型的流式版：userModelId 命中时优先使用该用户模型，失败再降级到系统模型 */
    public AiChatResult chatStream(Long modelId, Long userModelId, Long userId,
                                   List<Map<String, Object>> messages, StreamSink sink) {
        List<AiModel> chain = candidates(modelId, userModelId, userId);
        if (chain.isEmpty()) {
            return AiChatResult.fail("尚未配置可用的 AI 模型，请联系管理员在「AI 模型管理」中添加。");
        }
        List<String> errors = new ArrayList<>();
        int skipped = 0;
        boolean sawDead = false, sawRateLimit = false;
        for (AiModel m : chain) {
            // 与 chatChain 同一套冷却：402 欠费 / 401 鉴权的模型不再每次白撞
            if (coolingDown(m)) {
                skipped++;
                continue;
            }
            long t0 = System.currentTimeMillis();
            StringBuilder acc = new StringBuilder();
            StringBuilder think = new StringBuilder();
            Map<String, Object> usage = null;
            try {
                String key = cipher.decrypt(m.getApiKey());
                if (key == null || key.isBlank()) throw new IllegalStateException("API Key 为空或解密失败");

                Map<String, Object> body = new LinkedHashMap<>();
                body.put("model", m.getModel());
                body.put("temperature", 0.3);
                body.put("max_tokens", 16384);
                body.put("stream", true);
                // 部分平台（OpenAI/DeepSeek/智谱）支持在最后一个 chunk 带 usage；不支持的平台忽略即可
                body.put("stream_options", Map.of("include_usage", true));
                body.put("messages", messages);

                java.net.http.HttpRequest req = java.net.http.HttpRequest
                        .newBuilder(java.net.URI.create(baseUrlOf(m) + "/chat/completions"))
                        .timeout(Duration.ofSeconds(Math.max(30, streamTimeoutSec)))
                        .header("Authorization", "Bearer " + key.trim())
                        .header("Content-Type", "application/json")
                        .header("Accept", "text/event-stream")
                        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
                        .build();

                java.net.http.HttpResponse<java.util.stream.Stream<String>> resp =
                        streamingHttp.send(req, java.net.http.HttpResponse.BodyHandlers.ofLines());
                if (resp.statusCode() >= 400) {
                    String head;
                    try (var st = resp.body()) { head = st.limit(3).reduce("", (a, b) -> a + b); }
                    throw new IllegalStateException("HTTP " + resp.statusCode() + " " + head);
                }

                String sinkError = null;
                // 看门狗：N 秒内没有任何正文/思考片段就关流，把阻塞在 it.hasNext() 的线程踢出来。
                // 之前只有整体 600s 超时，模型卡住时用户要干等十分钟（实测 110 秒无输出只能手动停）。
                final java.util.concurrent.atomic.AtomicBoolean gotFirst = new java.util.concurrent.atomic.AtomicBoolean(false);
                final java.util.concurrent.ScheduledFuture<?> guard = FIRST_TOKEN_WATCHDOG.schedule(() -> {
                    if (!gotFirst.get()) {
                        log.warn("AI 首 token 超时（{}s，模型 {}），关闭响应流", firstTokenTimeoutSec, m.getName());
                        try { resp.body().close(); } catch (Exception ignore) { }
                    }
                }, Math.max(10, firstTokenTimeoutSec), java.util.concurrent.TimeUnit.SECONDS);
                // 整体时长看门狗：到点关流，避免模型限流/卡顿让请求挂满 10 分钟
                final java.util.concurrent.ScheduledFuture<?> hardCap = FIRST_TOKEN_WATCHDOG.schedule(() -> {
                    try { resp.body().close(); } catch (Exception ignore) { }
                }, Math.max(15, streamTimeoutSec), java.util.concurrent.TimeUnit.SECONDS);
                boolean timedOut = false;
                try {
                try (var lines2 = resp.body()) {
                    var it = lines2.iterator();
                    try {
                    while (it.hasNext()) {
                        String line = it.next();
                        if (line == null || !line.startsWith("data:")) continue;   // 忽略心跳/空行
                        String payload = line.substring(5).trim();
                        if (payload.isEmpty() || "[DONE]".equals(payload)) continue;
                        tools.jackson.databind.JsonNode node;
                        try { node = JSON.readTree(payload); } catch (Exception ignore) { continue; }
                        if (node.has("usage") && !node.get("usage").isNull()) {
                            usage = JSON.convertValue(node.get("usage"), Map.class);
                        }
                        var choices = node.path("choices");
                        if (!choices.isArray() || choices.isEmpty()) continue;
                        var delta = choices.get(0).path("delta");
                        String piece = delta.path("content").asText("");
                        String thinkPiece = delta.path("reasoning_content").asText("");
                        if (piece.isEmpty() && thinkPiece.isEmpty()) continue;
                        gotFirst.set(true);   // 真正拿到内容了，撤销看门狗
                        if (!piece.isEmpty()) acc.append(piece);
                        if (!thinkPiece.isEmpty()) think.append(thinkPiece);
                        try {
                            sink.accept(piece, thinkPiece.isEmpty() ? null : thinkPiece);
                        } catch (Exception se) {
                            // 客户端断开：停止读流，但保留已产出的内容
                            sinkError = "client-abort";
                            break;
                        }
                    }
                    } catch (Exception readEx) {
                        // 整体时长到点被看门狗关流（或网络中断）：已产出的内容照常返回，没产出才算失败
                        if (acc.isEmpty()) throw readEx;
                        timedOut = true;
                    }
                }
                } finally {
                    // 正常结束、抛出、客户端中断都要把两个定时任务取消，否则会一直挂在单线程调度器里
                    guard.cancel(false);
                    hardCap.cancel(false);
                }
                long ms = System.currentTimeMillis() - t0;
                if (timedOut) {
                    log.warn("AI 流式输出达到整体时长上限（{}s，模型 {}），返回已产出的 {} 字",
                            streamTimeoutSec, m.getName(), acc.length());
                }
                if (acc.isEmpty()) throw new IllegalStateException("模型未返回任何内容" + (sinkError == null ? "" : "（客户端中断）"));
                recordUsage(m, "chat", true, usage, ms, null);
                modelLastFail.remove(m.getId());   // 成功即清除失败记忆
                return new AiChatResult(acc.toString(), m.getModel(), m.getName(), ms, usage,
                        think.isEmpty() ? null : think.toString());
            } catch (Exception e) {
                long ms = System.currentTimeMillis() - t0;
                String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                if (why.contains("closed") || why.contains("cancel")) {
                    why = "模型 " + firstTokenTimeoutSec + " 秒内没有返回内容（首 token 超时）";
                }
                log.warn("AI 流式调用失败(name={}): {}", m.getName(), why);
                errors.add(m.getName() + ": " + why);
                recordUsage(m, "chat", false, null, ms, e.getMessage());
                // 流式路径的状态码只在异常文案里（"HTTP 402 ..."），这里解析出来交给同一套冷却逻辑
                java.util.regex.Matcher hm = java.util.regex.Pattern.compile("HTTP (\\d{3})").matcher(why);
                if (hm.find()) {
                    try {
                        int sc = Integer.parseInt(hm.group(1));
                        if (sc == 402 || sc == 401 || sc == 403) sawDead = true;
                        if (sc == 429) sawRateLimit = true;
                        modelLastFail.put(m.getId(), new FailInfo(sc, System.currentTimeMillis()));
                        markDead(m, sc);
                    } catch (NumberFormatException ignore) { }
                } else {
                    modelLastFail.put(m.getId(), new FailInfo(-1, System.currentTimeMillis()));
                }
            }
        }
        if (!errors.isEmpty()) log.warn("AI 流式全部候选模型均失败：{}", String.join("；", errors));
        String hint;
        if (sawDead && !sawRateLimit) {
            hint = "AI 服务暂时不可用：模型余额不足或密钥失效，请联系管理员处理（重试无效）。";
        } else if (sawRateLimit && !sawDead) {
            hint = "AI 服务当前访问繁忙（模型限流），请约 1 分钟后重试。";
        } else if (!errors.isEmpty()) {
            hint = "AI 服务暂时不可用：已依次尝试 " + errors.size() + " 个模型，均调用失败，请稍后重试。";
        } else if (skipped > 0) {
            hint = "AI 服务暂时不可用：当前模型因余额或密钥问题正在冷却，请联系管理员检查「AI 模型管理」。";
        } else {
            hint = "AI 服务暂时不可用，请稍后重试。";
        }
        return AiChatResult.fail(hint);
    }

    /** 该模型是否在失败冷却期内（402 欠费 / 401 鉴权失败后一段时间不再尝试） */
    private boolean coolingDown(AiModel m) {
        Long until = modelCooldownUntil.get(m.getId());
        if (until == null) return false;
        if (until <= System.currentTimeMillis()) {
            modelCooldownUntil.remove(m.getId());
            return false;
        }
        return true;
    }

    /** 按 HTTP 状态码决定是否让模型进入冷却：402/401/403 属于「不改配置不会自愈」 */
    private void markDead(AiModel m, int status) {
        if (status == 402 || status == 401 || status == 403) {
            modelCooldownUntil.put(m.getId(), System.currentTimeMillis() + DEAD_MODEL_COOLDOWN_MS);
            log.warn("AI 模型 {} 进入 {} 分钟冷却（HTTP {}，需充值或更换 Key）",
                    m.getName(), DEAD_MODEL_COOLDOWN_MS / 60_000, status);
        }
    }

    /** 沿给定候选链依次尝试（对话降级链与「测试连接」的单模型验证共用）；source 用于用量流水标记 */
    private AiChatResult chatChain(List<AiModel> chain, List<Map<String, Object>> messages, String source) {
        if (chain.isEmpty()) {
            return AiChatResult.fail("尚未配置可用的 AI 模型，请联系管理员在「AI 模型管理」中添加。");
        }
        // 管理员点「测试连接」时必须真打一次，否则充值后无法立刻验证
        boolean bypassCooldown = "test".equals(source);
        List<String> errors = new ArrayList<>();
        int skipped = 0;
        // 失败原因分类：决定最终提示是「去找管理员充值」还是「稍等再试」，两者对用户的下一步动作完全不同
        boolean sawDead = false, sawRateLimit = false;
        for (AiModel m : chain) {
            if (!bypassCooldown && coolingDown(m)) {
                skipped++;
                continue;
            }
            boolean rateRetried = false;
            while (true) {
                long t0 = System.currentTimeMillis();
                try {
                    RestClient c = clientFor(m);
                    String key = cipher.decrypt(m.getApiKey());
                    if (key == null || key.isBlank()) {
                        errors.add(m.getName() + ": API Key 为空或解密失败（主密钥变更）");
                        recordUsage(m, source, false, null, System.currentTimeMillis() - t0, "API Key 为空或解密失败");
                        break;
                    }
                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("model", m.getModel());
                    body.put("temperature", 0.3);
                    // 思考型模型（GLM-5.x、GPT-5.x、DeepSeek V4.1）会把思考过程计入 max_tokens，
                    // 实测一轮思考+回答可达 15K+ tokens，8192 会把答案截断，给足上限
                    body.put("max_tokens", 16384);
                    body.put("messages", messages);

                    Map<String, Object> resp = c.post()
                            .uri("/chat/completions")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(body)
                            .retrieve()
                            .body(Map.class);
                    String text = extractContent(resp);
                    long ms = System.currentTimeMillis() - t0;
                    if (text == null || text.isBlank()) {
                        errors.add(m.getName() + ": 模型返回为空");
                        recordUsage(m, source, false, null, ms, "模型返回为空");
                        break;
                    }
                    Map<String, Object> usage = usageOf(resp);
                    recordUsage(m, source, true, usage, ms, null);
                    modelLastFail.remove(m.getId());   // 成功即清除失败记忆，横幅会自己消失
                    return new AiChatResult(text, m.getModel(), m.getName(), ms, usage, extractReasoning(resp));
                } catch (org.springframework.web.client.RestClientResponseException re) {
                    int sc = re.getStatusCode().value();
                    if (sc == 402 || sc == 401 || sc == 403) sawDead = true;
                    if (sc == 429) sawRateLimit = true;
                    modelLastFail.put(m.getId(), new FailInfo(sc, System.currentTimeMillis()));
                    // 402 欠费 / 401 鉴权：进冷却，别再让后面每一次问答都白撞
                    markDead(m, sc);
                    if (sc == 429 && !rateRetried) {
                        // 429 多是瞬时并发，退避后重试一次同一模型，比直接降级更容易拿到答案
                        rateRetried = true;
                        log.warn("AI 模型限流(name={}, http=429)，{}ms 后重试一次", m.getName(), RATE_LIMIT_RETRY_MS);
                        sleepQuietly(RATE_LIMIT_RETRY_MS);
                        continue;
                    }
                    log.warn("AI 模型调用失败(name={}, http={}): {}", m.getName(), sc, re.getMessage());
                    errors.add(m.getName() + ": HTTP " + sc);
                    recordUsage(m, source, false, null, System.currentTimeMillis() - t0, "HTTP " + sc);
                    break; // 限流/服务端抖动/鉴权失败都换下一个模型再试
                } catch (Exception e) {
                    log.warn("AI 模型调用异常(name={}): {}", m.getName(), e.getMessage());
                    errors.add(m.getName() + ": " + e.getMessage());
                    modelLastFail.put(m.getId(), new FailInfo(-1, System.currentTimeMillis()));
                    recordUsage(m, source, false, null, System.currentTimeMillis() - t0, e.getMessage());
                    break;
                }
            }
        }
        // 失败细节只进日志：这段文案会被当答案落库并展示给普通用户，
        // 一旦拼上异常原文，内部端点 / 主机名等就可能泄露出去
        if (!errors.isEmpty()) {
            log.warn("AI 全部候选模型均失败：{}", String.join("；", errors));
        }
        String hint;
        if (sawDead && !sawRateLimit) {
            // 余额/密钥问题：让用户知道「再点一次也没用」，该找管理员，而不是无脑重试
            hint = "AI 服务暂时不可用：模型余额不足或密钥失效，请联系管理员处理（重试无效）。";
        } else if (sawRateLimit && !sawDead) {
            hint = "AI 服务当前访问繁忙（模型限流），请约 1 分钟后重试。";
        } else if (!errors.isEmpty()) {
            hint = "AI 服务暂时不可用：已依次尝试 " + errors.size() + " 个模型，均调用失败，请稍后重试。";
        } else if (skipped > 0) {
            hint = "AI 服务暂时不可用：当前模型因余额或密钥问题正在冷却，请联系管理员检查「AI 模型管理」。";
        } else {
            hint = "AI 服务暂时不可用，请稍后重试。";
        }
        return AiChatResult.fail(hint);
    }

    /** 退避等待（被打断时保留中断标记，不吞异常） */
    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    /** 记调用流水（用量统计的数据源）：绝不因记录失败影响正常调用 */
    private void recordUsage(AiModel m, String source, boolean success, Map<String, Object> usage,
                             long latencyMs, String error) {
        try {
            AiUsageLog row = new AiUsageLog();
            row.setModelId(m.getId());
            row.setModelName(m.getName());
            row.setModel(m.getModel());
            row.setSource(source);
            row.setSuccess(success);
            row.setPromptTokens(intOf(usage == null ? null : usage.get("prompt_tokens")));
            row.setCompletionTokens(intOf(usage == null ? null : usage.get("completion_tokens")));
            Object total = usage == null ? null : usage.get("total_tokens");
            row.setTotalTokens(total != null ? intOf(total)
                    : row.getPromptTokens() + row.getCompletionTokens());
            row.setLatencyMs(Math.max(0, latencyMs));
            if (error != null) {
                String e = error.length() > 280 ? error.substring(0, 280) : error;
                row.setError(e);
            }
            usageRepo.save(row);
        } catch (Exception ex) {
            log.warn("记录 AI 用量流水失败（不影响调用）: {}", ex.getMessage());
        }
    }

    private int intOf(Object o) {
        if (o instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(o)); } catch (Exception e) { return 0; }
    }

    /** 管理页「测试连接」：只测指定模型本身，不走降级链 —— 测 A 报 B 可用会误导排障 */
    public AiChatResult test(Long modelId) {
        AiModel m = repo.findById(modelId).orElse(null);
        if (m == null || !m.isEnabled()) return AiChatResult.fail("该模型配置不存在或已停用");
        List<Map<String, Object>> msgs = List.of(Map.<String, Object>of("role", "user", "content", "只回复两个字：正常"));
        return chatChain(List.of(m), msgs, "test");
    }

    private List<AiModel> candidates(Long modelId) {
        return candidates(modelId, null, null);
    }

    /** 候选链：用户私有模型（若指定）→ 指定系统模型 → 默认模型 → 其余启用模型（去重） */
    private List<AiModel> candidates(Long modelId, Long userModelId, Long userId) {
        // 只把 CHAT 用途的模型放进对话候选链（图像模型 cogview 等不能被当对话模型去试）
        List<AiModel> all = repo.findByEnabledTrueOrderBySortOrderAscIdAsc().stream()
                .filter(m -> m.getKind() == null || "CHAT".equalsIgnoreCase(m.getKind()))
                .toList();
        List<AiModel> chain = new ArrayList<>();
        // 用户私有模型优先（只认自己的、已启用的）
        if (userModelId != null && userId != null) {
            userModelRepo.findByIdAndUserId(userModelId, userId)
                    .filter(UserAiModel::isEnabled)
                    .ifPresent(um -> chain.add(toAiModel(um)));
        }
        if (modelId != null) {
            for (AiModel m : all) if (m.getId().equals(modelId)) chain.add(m);
        }
        if (chain.isEmpty()) {
            for (AiModel m : all) if (m.isDefaultModel()) { chain.add(m); break; }
        }
        if (chain.isEmpty() && !all.isEmpty()) chain.add(all.get(0));
        // 补位：优先补不在冷却期的模型，冷却中的（402 欠费 / 401 鉴权失败）排到最后。
        // 之前按 id 顺序补满 3 个，欠费的 deepseek/mimo 会占满名额，真正可用的 glm / Lighthouse
        // 反而进不了候选链 —— 12-24 报告「KB 模式只尝试 1 个模型、无兜底链」就是这条路径。
        List<AiModel> rest = new ArrayList<>(all);
        rest.sort(java.util.Comparator.comparingInt(m -> coolingDown(m) ? 1 : 0));   // 稳定排序，同组内保持原序
        for (AiModel m : rest) {
            if (chain.size() >= 3) break;               // 最多试 3 个，控制响应时长
            boolean dup = false;
            for (AiModel c : chain) if (c.getId().equals(m.getId())) dup = true;
            if (!dup) chain.add(m);
        }
        return chain;
    }

    /** 用户私有模型 → 临时 AiModel（id 取负数，避免与系统模型 id 冲突，也保证 RestClient 缓存 key 唯一） */
    private AiModel toAiModel(UserAiModel um) {
        AiModel m = new AiModel();
        long raw = um.getId() == null ? System.nanoTime() : um.getId();
        m.setId(-Math.abs(raw));
        m.setProvider(um.getProvider());
        m.setName(um.getName());
        m.setBaseUrl(um.getBaseUrl());
        m.setApiKey(um.getApiKey());
        m.setModel(um.getModel());
        m.setEnabled(um.isEnabled());
        m.setKind("CHAT");
        m.setContextWindow(um.getContextWindow());
        return m;
    }

    private String baseUrlOf(AiModel m) {
        return m.getBaseUrl() == null || m.getBaseUrl().isBlank()
                ? defaultBaseUrl(m.getProvider())
                : m.getBaseUrl().trim();
    }

    private RestClient clientFor(AiModel m) {
        return clients.computeIfAbsent(m.getId(), id -> {
            String base = baseUrlOf(m);
            RestClient.Builder b = RestClient.builder()
                    .baseUrl(base)
                    .requestFactory(timeoutRequestFactory());
            b = b.defaultHeader("Authorization", "Bearer " + cipher.decrypt(m.getApiKey()).trim());
            b = b.defaultHeader("Content-Type", "application/json");
            return b.build();
        });
    }

    /** 带连接/读取超时的请求工厂：不给超时，模型端 hang 住会把 Tomcat 线程一直钉着 */
    private static ClientHttpRequestFactory timeoutRequestFactory() {
        // JDK HttpClient 自身没有读超时，读超时由 JdkClientHttpRequestFactory 负责（注意 SF7 只有 setter，不能走构造参数）
        JdkClientHttpRequestFactory rf = new JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .build());
        rf.setReadTimeout(Duration.ofSeconds(120));
        return rf;
    }

    /** 常见平台默认端点（管理员留空时兜底，减少填错） */
    private String defaultBaseUrl(String provider) {
        if (provider == null) return "https://api.openai.com/v1";
        return switch (provider) {
            case AiModel.PROVIDER_OPENAI -> "https://api.openai.com/v1";
            case AiModel.PROVIDER_DASHSCOPE -> "https://dashscope.aliyuncs.com/compatible-mode/v1";
            case AiModel.PROVIDER_DEEPSEEK -> "https://api.deepseek.com/v1";
            case AiModel.PROVIDER_ZHIPU -> "https://open.bigmodel.cn/api/paas/v4";
            case AiModel.PROVIDER_OPENCODE -> "https://opencode.ai/inference/openai/v1";
            case AiModel.PROVIDER_MIMO -> "https://api.xiaomimimo.com/v1";
            default -> "https://api.openai.com/v1";
        };
    }

    @SuppressWarnings("unchecked")
    private String extractContent(Map<String, Object> resp) {
        if (resp == null) return null;
        Object choices = resp.get("choices");
        if (choices instanceof List<?> list && !list.isEmpty()) {
            Object first = list.get(0);
            if (first instanceof Map<?, ?> m) {
                Object msg = m.get("message");
                if (msg instanceof Map<?, ?> mm) {
                    Object content = mm.get("content");
                    if (content != null) return String.valueOf(content).trim();
                }
            }
        }
        Object err = resp.get("error");
        if (err != null) log.warn("模型返回错误: {}", err);
        return null;
    }

    /** 思考型模型的思考过程（DeepSeek / GLM 都放在 message.reasoning_content），非思考模型无此字段返回 null */
    private String extractReasoning(Map<String, Object> resp) {
        if (resp == null) return null;
        Object choices = resp.get("choices");
        if (choices instanceof List<?> list && !list.isEmpty()) {
            Object first = list.get(0);
            if (first instanceof Map<?, ?> m && m.get("message") instanceof Map<?, ?> mm) {
                Object r = mm.get("reasoning_content");
                if (r instanceof String s && !s.isBlank()) return s.trim();
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> usageOf(Map<String, Object> resp) {
        if (resp == null) return Map.of();
        Object u = resp.get("usage");
        if (u instanceof Map) return (Map<String, Object>) u;
        return Map.of();
    }

    /** 一次调用的完整结果：文本 + 实际用的模型 + 耗时 + token 用量 + 思考过程（思考型模型才有） */
    public record AiChatResult(String text, String model, String modelName, long latencyMs,
                               Map<String, Object> usage, String reasoning) {

        static AiChatResult fail(String msg) {
            return new AiChatResult(msg, "", "", 0, Map.of(), null);
        }

        /** 成功 = 拿到了真实模型应答（model 非空）。失败文案也写在 text 里，所以不能用 text 判断 */
        public boolean ok() {
            return model != null && !model.isBlank();
        }
    }
}
