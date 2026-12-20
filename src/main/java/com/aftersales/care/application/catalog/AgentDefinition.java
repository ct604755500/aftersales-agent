package com.aftersales.care.application.catalog;

import jakarta.validation.constraints.*;

/**
 * 新建自定义助手时填写的配置。即使前端传入 draft=false，服务端也会先保存草稿，需要审核通过才能使用。
 *
 * @param code 助手标识。再次使用同一标识会新建一个版本
 * @param title 页面显示的助手名称
 * @param prompt 告诉助手应该做什么、怎样回答的系统指令
 * @param skill 这个版本专用的技能说明，描述完成任务的步骤
 * @param knowledge 知识来源。NONE 表示不查知识库，INTERNAL 查内部文本，WEKNORA 查部署时指定的远程库
 * @param modelPolicy SELECT 允许在对话时选择模型，SYSTEM 只使用系统模型
 * @param retainContext 是否在下一轮回答时参考前面的问答。关闭后仍会保存运行记录
 * @param compact 是否允许在本轮对话过长时压缩提供给模型的内容
 * @param knowledgeTool 是否开放只读工具 knowledge_lookup，让助手主动查看本次检索结果
 * @param draft 为兼容旧请求保留的字段，不能用来跳过审核
 */
public record AgentDefinition(
        @Pattern(regexp = "[a-z][a-z0-9-]{1,35}") @NotNull String code,
        @NotBlank @Size(max = 60) String title,
        @NotBlank @Size(max = 3000) String prompt,
        @NotBlank @Size(max = 2600) String skill,
        @Pattern(regexp = "NONE|INTERNAL|WEKNORA") String knowledge,
        @Pattern(regexp = "SELECT|SYSTEM") String modelPolicy,
        Boolean retainContext,
        Boolean compact,
        boolean knowledgeTool,
        boolean draft) {
    /** 为没有指定知识库的旧版调用创建配置，默认不授予知识库访问权限。 */
    public AgentDefinition(String code, String title, String prompt, String skill) {
        this(code, title, prompt, skill, "NONE", "SELECT", true, true, false, false);
    }
}
