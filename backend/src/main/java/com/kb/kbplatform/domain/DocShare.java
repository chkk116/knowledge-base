/*
 * Copyright (c) 2026 北寻·浅光
 * 本源代码基于 AGPL-3.0 许可证开源，详见仓库根目录 LICENSE 文件。
 */

package com.kb.kbplatform.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "kb_doc_share", indexes = {
        @Index(name = "idx_docshare_owner", columnList = "ownerId"),
        @Index(name = "idx_docshare_status", columnList = "status")
})
public class DocShare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(nullable = false)
    private Long ownerId;

    /** ACTIVE（可用）/ ARCHIVED（归档） */
    @Column(length = 20)
    private String status = "ACTIVE";

    /** 空间类型：PERSONAL（个人专属，仅所有者可见）/ TEAM（团队共享，可加成员） */
    @Column(length = 20)
    private String type = "TEAM";

    /** 空间容量上限（字节）；仅 TEAM 有意义，null 表示不限制（仅受用户总帽约束） */
    @Column(nullable = true)
    private Long capacity;

    /** 空间主题色（前端色板键，如 indigo/teal/rose），null 由前端按 id 兜底配色 */
    @Column(length = 20)
    private String color;

    // ---- 空间安全属性（空间管理员可配置，对空间内全部现有与新建文档统一生效，并与单文档属性叠加）----
    /** 空间级禁止复制：禁止空间内所有文档的正文选中、Ctrl+C 与右键复制 */
    @Column(name = "no_copy", nullable = false, columnDefinition = "boolean default false")
    private boolean noCopy = false;

    /** 空间级防截屏/防录屏：Android FLAG_SECURE、Windows SetWindowDisplayAffinity、Web 失焦遮罩与水印 */
    @Column(name = "no_capture", nullable = false, columnDefinition = "boolean default false")
    private boolean noCapture = false;

    /** 空间级强制个人水印：在空间内所有文档阅读/编辑区域叠加访问者姓名与时间水印 */
    @Column(name = "watermark", nullable = false, columnDefinition = "boolean default false")
    private boolean watermark = false;

    /** 空间级禁止导出与外部编辑器打开：服务端拦截 Office/ZIP 导出，客户端隐藏导出与外部打开入口 */
    @Column(name = "no_export", nullable = false, columnDefinition = "boolean default false")
    private boolean noExport = false;

    @Transient
    private String ownerName;

    @Transient
    private String myPermission;

    /** 成员快照（前 5 个：userId/displayName/avatar），列表页头像堆叠展示用 */
    @Transient
    private java.util.List<java.util.Map<String, Object>> members;

    /** 成员总数（不含所有者） */
    @Transient
    private Long memberCount;

    /** 空间已用字节数（content + yjs_state 之和），由 listMine 注入，用于列表卡片容量展示 */
    @Transient
    private Long used;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    /**
     * 软删除时间：非 null 表示已进回收站（status 同时置 DELETED），30 天后由定时任务硬删。
     * 2026-12-05 N146：此前删空间是硬删，空间里的文档/版本/权限一并消失且无恢复接口，
     * 一次误删即永久丢数据（实测丢了空间 10 + 文档 32）。改成软删后至少 30 天内可恢复。
     */
    private LocalDateTime deletedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getType() { return type; }
    public void setType(String type) { this.type = (type != null && ("PERSONAL".equals(type) || "TEAM".equals(type))) ? type : "TEAM"; }

    public Long getCapacity() { return capacity; }
    public void setCapacity(Long capacity) { this.capacity = capacity; }

    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }

    public boolean isNoCopy() { return noCopy; }
    public void setNoCopy(boolean noCopy) { this.noCopy = noCopy; }

    public boolean isNoCapture() { return noCapture; }
    public void setNoCapture(boolean noCapture) { this.noCapture = noCapture; }

    public boolean isWatermark() { return watermark; }
    public void setWatermark(boolean watermark) { this.watermark = watermark; }

    public boolean isNoExport() { return noExport; }
    public void setNoExport(boolean noExport) { this.noExport = noExport; }

    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }

    public String getMyPermission() { return myPermission; }
    public void setMyPermission(String myPermission) { this.myPermission = myPermission; }

    public java.util.List<java.util.Map<String, Object>> getMembers() { return members; }
    public void setMembers(java.util.List<java.util.Map<String, Object>> members) { this.members = members; }

    public Long getMemberCount() { return memberCount; }
    public void setMemberCount(Long memberCount) { this.memberCount = memberCount; }

    public Long getUsed() { return used; }
    public void setUsed(Long used) { this.used = used; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public LocalDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(LocalDateTime deletedAt) { this.deletedAt = deletedAt; }

}
