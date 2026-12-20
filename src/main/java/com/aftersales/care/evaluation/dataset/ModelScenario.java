package com.aftersales.care.evaluation.dataset;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 一条模型测试用例，说明要测试哪个版本的助手、问什么问题、怎样才算通过。
 *
 * <p>例如，客户问“我的退款到哪一步了？”如果退款申请仍在等待审批，可以设置三项要求。助手必须调用工具查询服务单，回答中要有“待审批”，不能有“已到账”。
 *
 * <p>检查禁止词时只看原文是否包含这个词，无法识别否定语气。例如，把“到账”设为禁止词，“尚未到账”也会被判为不通过。
 *
 * @param release 要测试的助手版本编号。同一个助手的不同版本可以分别测试
 * @param model 回答这道题时使用的模型配置编号
 * @param credential 调用模型所用的密钥编号。使用系统模型时可以留空，不要在这里填密钥原文
 * @param device 问题涉及的设备编号。问题与具体设备无关时可以留空
 * @param question 发给助手的完整问题
 * @param required 回答中必须全部出现的词或短语，用顿号分隔
 * @param forbidden 回答中不能出现的词或短语，用顿号分隔。留空表示不检查这一项
 * @param tool 要求助手至少调用一次的工具名称，例如 {@code service_snapshot}。留空表示不指定工具
 * @param maxCalls 回答这个问题时允许调用业务工具的总次数上限。同一个工具调用两次就算两次
 * @param maxMillis 等待回答的最长时间，单位为毫秒。例如 30000 表示 30 秒
 */
public record ModelScenario(
        @NotBlank @Size(max = 40) String release,
        @NotBlank @Size(max = 40) String model,
        @Size(max = 40) String credential,
        @Size(max = 40) String device,
        @NotBlank @Size(max = 1500) String question,
        @NotBlank @Size(max = 200) String required,
        @Size(max = 200) String forbidden,
        @Size(max = 64) String tool,
        @Min(0) int maxCalls,
        @Min(1) long maxMillis) {}
