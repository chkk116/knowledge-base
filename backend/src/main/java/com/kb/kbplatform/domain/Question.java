/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.List;

@Entity
@Table(name = "kb_question")
public class Question {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** SINGLE 单选 / MULTI 多选 / JUDGE 判断 / FILL 填空 / ESSAY 简答 */
    @Column(nullable = false)
    private String type = "SINGLE";

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(columnDefinition = "TEXT")
    private String analysis;          // 答案解析

    private int difficulty = 1;       // 1~5

    private String category;

    private Long creatorId;

    /** 来源协作空间 id（AI 按文档出题或手工绑定时写入，供「易错条款」精确归因） */
    @Column(name = "source_share_id")
    private Long sourceShareId;

    /** 来源文档 id */
    @Column(name = "source_doc_id")
    private Long sourceDocId;

    /** 来源原文条款/段落摘录（按段落编号回查原文，避免 AI 改写或编造） */
    @Column(name = "source_quote", columnDefinition = "TEXT")
    private String sourceQuote;

    /** 题目绑定时来源文档的更新时间快照（文档修订后可提示「原文已改版」） */
    @Column(name = "source_doc_updated_at")
    private LocalDateTime sourceDocUpdatedAt;

    private LocalDateTime createdAt = LocalDateTime.now();

    @Transient
    private List<QuestionOption> options;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getAnalysis() { return analysis; }
    public void setAnalysis(String analysis) { this.analysis = analysis; }
    public int getDifficulty() { return difficulty; }
    public void setDifficulty(int difficulty) { this.difficulty = difficulty; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public Long getCreatorId() { return creatorId; }
    public void setCreatorId(Long creatorId) { this.creatorId = creatorId; }
    public Long getSourceShareId() { return sourceShareId; }
    public void setSourceShareId(Long sourceShareId) { this.sourceShareId = sourceShareId; }
    public Long getSourceDocId() { return sourceDocId; }
    public void setSourceDocId(Long sourceDocId) { this.sourceDocId = sourceDocId; }
    public String getSourceQuote() { return sourceQuote; }
    public void setSourceQuote(String sourceQuote) { this.sourceQuote = sourceQuote; }
    public LocalDateTime getSourceDocUpdatedAt() { return sourceDocUpdatedAt; }
    public void setSourceDocUpdatedAt(LocalDateTime sourceDocUpdatedAt) { this.sourceDocUpdatedAt = sourceDocUpdatedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public List<QuestionOption> getOptions() { return options; }
    public void setOptions(List<QuestionOption> options) { this.options = options; }
}
