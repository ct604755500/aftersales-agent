package com.aftersales.care.application.model;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;

/**
 * 添加个人模型时填写的计费设置。
 *
 * @param host 已获准使用的供应商主机名
 * @param model 供应商识别的模型名称
 * @param priceIn 每百万输入 Token 的价格，单位为元
 * @param priceOut 每百万输出 Token 的价格，单位为元
 * @param quota 累计可用的 Token 数。发起调用前检查已用额度，单次回答可能使总量超过上限
 */
public record ModelForm(
        @NotBlank String host,
        @Pattern(regexp = "[A-Za-z0-9_./:-]{1,90}") @NotNull String model,
        @DecimalMin("0") @Digits(integer = 9, fraction = 6) @NotNull BigDecimal priceIn,
        @DecimalMin("0") @Digits(integer = 9, fraction = 6) @NotNull BigDecimal priceOut,
        @Min(1) long quota) {}
