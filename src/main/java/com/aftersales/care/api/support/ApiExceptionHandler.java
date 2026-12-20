package com.aftersales.care.api.support;

import static com.aftersales.care.observability.tracing.TraceContext.trace;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 把接口异常转换为页面能显示的错误说明，并提供追踪号供排查。 */
@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 业务条件不满足时，告诉用户失败原因并返回追踪号。 */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> bad(IllegalArgumentException e) {
        return problem(400, e.getMessage());
    }

    /** 输入格式或长度有误时，只提示检查字段，避免把输入的密钥带回页面。 */
    @ExceptionHandler({
        org.springframework.web.bind.MethodArgumentNotValidException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.web.bind.MissingServletRequestParameterException.class
    })
    ResponseEntity<?> invalid(Exception e) {
        return problem(400, "字段格式或长度不符合要求");
    }

    /** 保存的数据与已有记录冲突时，提示用户刷新核对，不暴露数据库语句。 */
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    ResponseEntity<?> conflict() {
        return problem(409, "数据冲突，请刷新核对后重试");
    }

    /** 处理未预料的错误。日志只记异常类型和追踪号，用户可以凭追踪号排查。 */
    @ExceptionHandler(Exception.class)
    ResponseEntity<?> error(Exception e) {
        LOG.error("request failed trace={} class={}", trace(), e.getClass().getName());
        return problem(500, "操作未完成，请凭追踪号核对");
    }

    /** 用相同的格式返回错误说明和追踪号，方便前端统一显示。 */
    private ResponseEntity<?> problem(int code, String msg) {
        return ResponseEntity.status(code).body(Map.of("error", msg, "trace", trace()));
    }
}
