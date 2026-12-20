package com.aftersales.care.application.conversation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 用户发给助手的一条消息，以及本轮对话选用的配置。
 *
 * @param release 具体的助手版本编号，切换版本时需要新建会话
 * @param session 多轮对话共用的会话编号，同一段对话的追问要沿用它
 * @param device 页面上选择的设备编号。还不清楚是哪台设备时可以留空
 * @param content 用户这一次输入的原话
 * @param model rules 使用本地规则，system 使用系统模型，其他值表示个人模型配置编号
 * @param credential 个人密钥的编号。密钥原文不随问题发送
 */
public record ChatRequest(
        @NotBlank @Size(max = 40) String release,
        @NotNull @Pattern(regexp = "[a-zA-Z0-9-]{8,40}") String session,
        @Size(max = 40) String device,
        @NotBlank @Size(max = 1500) String content,
        @NotBlank @Size(max = 40) String model,
        @Size(max = 40) String credential) {}
