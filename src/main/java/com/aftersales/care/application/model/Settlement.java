package com.aftersales.care.application.model;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** 财务核对一条供应商账单时填写的实际金额和账单行号。登记账单不会发起付款。 */
public record Settlement(
        @NotNull @DecimalMin("0") @Digits(integer = 13, fraction = 9) BigDecimal amount,
        @NotNull @Pattern(regexp = "[a-zA-Z0-9._/-]{3,96}") String reference) {}
