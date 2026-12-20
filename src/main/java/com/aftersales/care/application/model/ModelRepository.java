package com.aftersales.care.application.model;

import com.aftersales.care.domain.identity.Actor;
import java.util.List;
import java.util.Map;

/** 保存个人模型配置和加密后的密钥，检查它们能否由同一个用户配对使用。 */
public interface ModelRepository {
    /** 检查库里是否已保存过加密的 API 密钥。若原来的主密钥丢失，不能自动换一把新的，否则旧数据将无法解密。 */
    boolean hasCredentials();

    /** 列出该用户配置的模型、输入输出单价和 Token 额度。 */
    List<Map<String, Object>> profiles(Actor actor);

    /** 只查密钥名称、所属供应商和使用限制等信息，避免把密钥内容发给浏览器。 */
    List<Map<String, Object>> credentials(Actor actor);

    /** 为用户添加一个模型配置，旧记录保留原来的价格。 */
    void create(Actor actor, ModelForm m);

    /** 保存加密后的 API 密钥，并记录它属于谁、可以在哪个供应商使用。 */
    void save(
            String ref,
            Actor actor,
            String label,
            String host,
            String ciphertext,
            String modelRef,
            Long expiresAt);

    /** 停用用户自己的密钥，但不删除它与历史调用的关联。 */
    boolean disable(Actor actor, String key);

    /** 确认模型和密钥都属于该用户、供应商相同且授权有效，才把配置交给模型调用服务。 */
    Map<String, Object> authorized(Actor a, String profile, String ref);

    /** 每次请求模型前重新检查密钥，防止对话中途已停用或过期的密钥被继续使用。 */
    boolean active(String ref);
}
