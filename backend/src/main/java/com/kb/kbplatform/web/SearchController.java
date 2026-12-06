/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.web;

import com.kb.kbplatform.service.SearchService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class SearchController {

    private final SearchService svc;

    public SearchController(SearchService svc) { this.svc = svc; }

    /** 关键词检索。
     *  page / size 可选：不传（或 size<=0）时返回全部结果，保持老客户端与前端「一次拉全再前端分页」的原行为；
     *  传了 size 才按页切片。此前这两个参数完全不存在，传了也被忽略、恒返回全量（N70）。 */
    @GetMapping("/search")
    public List<Map<String, Object>> search(@RequestParam(required = false) String q,
                                            @RequestParam(required = false) String category,
                                            @RequestParam(required = false) String author,
                                            @RequestParam(required = false) String sort,
                                            @RequestParam(required = false) Integer days,
                                            @RequestParam(required = false) String tags,
                                            @RequestParam(required = false) Integer page,
                                            @RequestParam(required = false) Integer size) {
        // 缺 q 时 @RequestParam 强制校验抛的异常会被全局处理器包成 500，
        // 语义上应该是「参数不对」→ 400（N131）。
        //
        // 但「只按作者检索」是合法用法：搜索页的作者 tab 就是发 q='' + author=关键词，
        // 前端至今这么调。N131 的 400 条件必须放宽到「q 与 author 同时为空」，
        // 否则整页搜索全灭（N150，2026-12-06 实测 5/5 失败）。
        boolean noKeyword = (q == null || q.isBlank());
        boolean noAuthor = (author == null || author.isBlank());
        if (noKeyword && noAuthor) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "缺少搜索关键词 q");
        }
        List<Map<String, Object>> all = svc.hybrid(q, category, author, sort, days, tags);
        if (size == null || size <= 0) return all;
        int p = (page == null || page < 0) ? 0 : page;
        int from = Math.min(p * size, all.size());
        int to = Math.min(from + size, all.size());
        return all.subList(from, to);
    }
}
