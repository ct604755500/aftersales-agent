package com.aftersales.care.agent.harness;

/**
 * 同一个助手可以有多个版本。会话创建后继续使用选定版本的指令和技能，调用时再检查用户的密钥。
 *
 * @param id 这个版本的唯一编号，对话和评测都用它指定版本
 * @param code 跨版本保持不变的助手标识，例如 care
 * @param revision 同一个助手的版本序号。新环境只安装当前内置版本，可能跳过历史版本
 * @param title 页面显示的助手名称
 * @param prompt 告诉助手应该做什么、怎样回答的系统指令
 * @param skill 这个版本专用的技能说明，描述完成任务的步骤
 * @param knowledge 知识来源。NONE 表示不查知识库，INTERNAL 查内部文本，WEKNORA 查部署时指定的远程库
 * @param modelPolicy SELECT 允许在对话时选择模型，SYSTEM 只使用系统模型
 * @param retainContext 是否在下一轮回答时参考前面的问答。关闭后仍会保存运行记录
 * @param compact 是否允许在本轮对话过长时压缩提供给模型的内容
 * @param knowledgeTool 是否开放只读工具 knowledge_lookup，让助手主动查看本次检索结果
 * @param draft 为 true 时仅管理员可以调试，普通用户不能使用
 */
public record AgentRelease(
        String id,
        String code,
        int revision,
        String title,
        String prompt,
        String skill,
        String knowledge,
        String modelPolicy,
        boolean retainContext,
        boolean compact,
        boolean knowledgeTool,
        boolean draft) {
    /** 创建内置助手的初始版本，使用默认的模型选择和上下文设置。 */
    public AgentRelease(
            String id, String code, int revision, String title, String prompt, String skill) {
        this(id, code, revision, title, prompt, skill, "NONE", "SELECT", true, true, false, false);
    }
}
