package com.aftersales.care.application.aftersales;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Objects;

/**
 * 客户或客服一次提交的售后要求。一张服务单可以有多项申请，各项分别办理。
 *
 * @param device 设备编号。客户暂时无法确认时可以先留空，之后再补订单
 * @param summary 问题描述和希望得到的处理
 * @param kinds 申请类型列表，例如维修和退款。退款与换货不能同时申请
 * @param requestId 本次提交的唯一编号。网络中断后重试沿用原编号，修改内容后需要换新编号
 * @param sourceClaim 从原申请发起关联业务时填写原申请编号，例如被投诉的维修申请
 * @param impact 对生产的影响，例如减产或停产
 * @param expected 客户希望的服务时间。工程师是否能按时到场，还要另行确认
 * @param site 实际需要提供服务的地点
 */
public record OpenCase(
        @Size(max = 40) String device,
        @NotBlank @Size(max = 1500) String summary,
        @NotEmpty @Size(max = 5) List<@NotBlank String> kinds,
        @Pattern(regexp = "[A-Za-z0-9_-]{8,64}") @NotNull String requestId,
        @Size(max = 40) String sourceClaim,
        @Size(max = 32) String impact,
        @Size(max = 120) String expected,
        @Size(max = 150) String site) {
    /** 从已有申请发起关联业务，例如针对维修服务投诉。预约信息可以稍后再填。 */
    public OpenCase(
            String device,
            String summary,
            List<String> kinds,
            String requestId,
            String sourceClaim) {
        this(device, summary, kinds, requestId, sourceClaim, null, null, null);
    }

    /** 直接创建一张新服务单，无需引用以前的申请。 */
    public OpenCase(String device, String summary, List<String> kinds, String requestId) {
        this(device, summary, kinds, requestId, null);
    }

    /** 去掉设备编号两端的空格。未选设备统一记为空字符串，方便重试时比较两次提交。 */
    public OpenCase {
        device = Objects.toString(device, "").strip();
    }
}
