package com.aftersales.care.infrastructure.storage;

import static com.aftersales.care.domain.shared.BusinessRules.check;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.aftersales.care.application.model.CredentialCipher;
import com.aftersales.care.application.model.ModelRepository;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** 用主密钥保护用户保存的 API 密钥。解密时还要核对所属账号、密钥编号和供应商。 */
@Component
public final class AesCredentialCipher implements CredentialCipher {
    private final String master;

    /** 启动时查找主密钥。如果库里已有加密数据但本机密钥丢失，停止初始化，避免旧数据无法解密。 */
    public AesCredentialCipher(Environment env, ModelRepository repository) {
        master = loadMaster(env, repository);
    }

    /** 检查是否提供了主密钥。具体的编码和长度在加密或解密时再检查。 */
    public boolean available() {
        return !master.isBlank();
    }

    /** 用本次生成的随机数和账号等信息加密 API 密钥，返回可存入数据库的 Base64 文本。 */
    public String encrypt(String aad, String value) {
        return crypt(true, aad, value);
    }

    /** 只有账号、密钥编号和供应商都与加密时一致，才能还原这条密钥。 */
    public String decrypt(String aad, String value) {
        return crypt(false, aad, value);
    }

    /** 优先读取配置中的主密钥。只有本地开发环境没有旧密文时，才允许新建密钥文件，且不能覆盖现有文件。 */
    private static String loadMaster(Environment env, ModelRepository repository) {
        String configured = env.getRequiredProperty("care.master-key");
        if (!configured.isBlank()
                || !env.acceptsProfiles(org.springframework.core.env.Profiles.of("local")))
            return configured;
        // 本地密钥文件与数据库分开保管。已有密文时要找回原文件，重新生成的密钥无法解开旧数据。
        Path file = java.nio.file.Path.of("config", "vault-local.key");
        try {
            if (java.nio.file.Files.notExists(file)) {
                if (repository.hasCredentials())
                    throw new IllegalStateException("请恢复 config/vault-local.key");
                java.nio.file.Files.createDirectories(file.getParent());
                byte[] bytes = new byte[32];
                new SecureRandom().nextBytes(bytes);
                java.nio.file.Files.writeString(
                        file,
                        Base64.getEncoder().encodeToString(bytes),
                        java.nio.file.StandardOpenOption.CREATE_NEW);
            }
            return java.nio.file.Files.readString(file).strip();
        } catch (java.io.IOException e) {
            throw new IllegalStateException("无法访问本机密钥文件", e);
        }
    }

    /**
     * 用 AES-GCM 加密或解密 API 密钥，同时校验它是否仍属于原来的账号和供应商。 保存时先放 12 字节随机数，再放密文和校验标签。解密失败时只提示检查配置，避免泄露密钥细节。
     */
    private String crypt(boolean encrypt, String aad, String value) {
        try {
            byte[] secret = Base64.getDecoder().decode(master);
            check(secret.length == 32, "请配置 32 字节 Base64 主密钥");
            byte[] bytes = encrypt ? value.getBytes(UTF_8) : Base64.getDecoder().decode(value);
            byte[] nonce = encrypt ? new SecureRandom().generateSeed(12) : Arrays.copyOf(bytes, 12);
            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(
                    encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                    new SecretKeySpec(secret, "AES"),
                    new GCMParameterSpec(128, nonce));
            aes.updateAAD(aad.getBytes(UTF_8));
            if (!encrypt) return new String(aes.doFinal(bytes, 12, bytes.length - 12), UTF_8);
            byte[] body = aes.doFinal(bytes);
            return Base64.getEncoder()
                    .encodeToString(
                            java.nio.ByteBuffer.allocate(12 + body.length)
                                    .put(nonce)
                                    .put(body)
                                    .array());
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalArgumentException("请检查主密钥和凭据配置");
        }
    }
}
