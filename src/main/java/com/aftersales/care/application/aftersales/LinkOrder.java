package com.aftersales.care.application.aftersales;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 为已经提交的申请补选设备。
 *
 * @param device 客户订单中的设备编号
 * @param revision 打开申请时看到的版本号，用来检查期间是否有人改过这张单
 */
public record LinkOrder(@NotBlank @Size(max = 40) String device, @Min(0) int revision) {}
