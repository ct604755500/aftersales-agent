package com.aftersales.care.application.complaint;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/**
 * 办理一项售后申请时提交的内容。不同操作需要的字段不同。 例如，催办只需要说明和版本号，登记退款到账还需要准确的金额和财务流水号。
 *
 * @param action 要执行的操作，例如受理、派工或登记到账
 * @param note 办理说明或审核意见，不能代替金额和凭证号
 * @param revision 打开页面时的申请版本号。其他人修改后需要先刷新
 * @param contact 更改服务安排时选定的授权联系人编号
 * @param channel 服务方式，例如远程或上门
 * @param expected 客户期望的服务时间
 * @param amount 退款送审时填写申请金额，登记到账时填写实际核对的金额，单位为元
 * @param reference 退款到账时的财务流水号，或换货交接时的设备编号
 * @param parts 维修更换的配件
 * @param hours 本次维修的工时，单位为小时
 * @param fee 本次维修费用，单位为元
 * @param quoted 客户是否确认过报价
 * @param rating 回访满意度，1 到 5 分
 * @param feedback 回访时判断问题已解决、原问题复发或出现新问题
 */
public record ClaimAction(
        @NotBlank String action,
        @NotBlank @Size(max = 1500) String note,
        @Min(0) int revision,
        @Size(max = 48) String contact,
        @Size(max = 20) String channel,
        @Size(max = 120) String expected,
        @Positive @Digits(integer = 13, fraction = 2) BigDecimal amount,
        @Size(max = 80) String reference,
        @Size(max = 240) String parts,
        @Min(0) @Max(500) BigDecimal hours,
        @Min(0) @Digits(integer = 13, fraction = 2) BigDecimal fee,
        Boolean quoted,
        @Min(1) @Max(5) Integer rating,
        @Size(max = 20) String feedback) {
    /** 用于受理、催办等无需额外资料的操作。提交操作名称、办理说明和当前版本号即可。 */
    public ClaimAction(String action, String note, int revision) {
        this(
                action, note, revision, null, null, null, null, null, null, null, null, null, null,
                null);
    }
}
