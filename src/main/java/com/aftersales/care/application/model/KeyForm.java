package com.aftersales.care.application.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 用户新建密钥时填写的内容。保存后，页面只用密钥编号选择它。
 *
 * @param label 方便用户辨认这把密钥的名称
 * @param host 密钥适用的供应商主机名
 * @param key 只在保存时提交的密钥原文，不能写进日志
 * @param modelRef 限定使用的个人模型配置编号。留空时可供同一账号在同一供应商下的模型使用
 * @param expiresAt 失效时间的毫秒时间戳。留空表示不设有效期
 */
public record KeyForm(
        @NotBlank @Size(max = 60) String label,
        @NotBlank String host,
        @NotBlank @Size(max = 1024) String key,
        @Size(max = 40) String modelRef,
        Long expiresAt) {
    /** 创建可供同一用户在相同供应商下多个模型使用的密钥，不限定过期时间。 */
    public KeyForm(String label, String host, String key) {
        this(label, host, key, null, null);
    }
}
