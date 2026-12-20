package com.aftersales.care.application.model;

/** 负责加密和还原调用模型所需的 API 密钥，防止密文被移到其他账号使用。 */
public interface CredentialCipher {
    /** 检查服务端是否配置了加密密钥。这个检查无法验证供应商的 API 密钥是否有效。 */
    boolean available();

    /** 加密个人密钥，同时绑定用户名、密钥编号和供应商，防止密文被移到其他账号下使用。 */
    String encrypt(String aad, String value);

    /** 核对密文和所属账号等信息，确认一致后才解密，供服务端调用模型。 */
    String decrypt(String aad, String value);
}
