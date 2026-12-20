package com.aftersales.care.application.catalog;

import com.aftersales.care.agent.harness.AgentRelease;
import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 保存每个助手版本当时的指令、技能和使用限制，让旧会话可以继续使用原配置。 */
public interface ReleaseRepository {
    /** 列出用户可见的助手版本。列表只需要基本配置，无需读取完整提示词和技能正文。 */
    List<Map<String, Object>> visible(Actor actor);

    /** 按版本编号读取当时保存的配置。是否允许当前用户查看，由助手目录服务判断。 */
    Optional<AgentRelease> find(String id);

    /** 查找指定助手已保存的最高版本。安装内置提示词时据此判断是否需要升级。 */
    Optional<AgentRelease> latest(String code);

    /** 同一个助手的版本号从 1 开始，每次新建版本加 1。 */
    int nextRevision(String code);

    /** 新增一份版本配置，不覆盖以前的内容，旧会话仍可使用原版本。 */
    void save(AgentRelease r);
}
