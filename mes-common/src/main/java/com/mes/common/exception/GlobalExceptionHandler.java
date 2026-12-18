package com.mes.common.exception;

import com.mes.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.method.annotation.RequestHeaderMethodArgumentResolver;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.sql.SQLIntegrityConstraintViolationException;

/**
 * 全局异常处理器
 * 统一处理系统中的各类异常，返回标准化响应
 */
@Slf4j
@RestControllerAdvice
@Order(-1)
public class GlobalExceptionHandler {

    /**
     * 处理业务异常
     */
    @ExceptionHandler(BizException.class)
    public Result<Void> handleBizException(BizException e, HttpServletResponse response) {
        int code = e.getCode();
        response.setStatus(switch (code) {
            case 401 -> HttpStatus.UNAUTHORIZED.value();
            case 403 -> HttpStatus.FORBIDDEN.value();
            case 404 -> HttpStatus.NOT_FOUND.value();
            default -> HttpStatus.BAD_REQUEST.value();
        });
        if (code == 401) {
            log.warn("认证失败: {}", e.getMessage());
        } else {
            log.warn("业务异常: {}", e.getMessage());
        }
        return Result.fail(code, e.getMessage());
    }

    /**
     * 处理参数校验异常（@Valid注解）
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleValidation(MethodArgumentNotValidException e) {
        StringBuilder errors = new StringBuilder();
        e.getBindingResult().getAllErrors().forEach(error -> {
            String fieldName = ((FieldError) error).getField();
            String errorMessage = error.getDefaultMessage();
            errors.append(fieldName).append(": ").append(errorMessage).append("; ");
        });
        String message = errors.length() > 0 ? errors.toString() : "参数校验失败";
        log.error("参数校验失败: {}", message);
        return Result.fail(400, message);
    }

    /**
     * 处理参数绑定异常
     */
    @ExceptionHandler(BindException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleBindException(BindException e) {
        StringBuilder errors = new StringBuilder();
        e.getBindingResult().getAllErrors().forEach(error -> {
            String fieldName = ((FieldError) error).getField();
            String errorMessage = error.getDefaultMessage();
            errors.append(fieldName).append(": ").append(errorMessage).append("; ");
        });
        String message = errors.length() > 0 ? errors.toString() : "参数绑定失败";
        log.error("参数绑定失败: {}", message);
        return Result.fail(400, message);
    }

    /**
     * 处理请求体解析异常
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleHttpMessageNotReadable(HttpMessageNotReadableException e) {
        log.error("请求体解析失败: {}", e.getMessage());
        return Result.fail(400, "请求体解析失败，请检查 JSON 格式与字段类型");
    }

    /**
     * 处理参数类型不匹配异常
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        String message = String.format("参数 '%s' 类型错误: 期望 %s，实际 %s", 
            e.getName(), 
            e.getRequiredType() != null ? e.getRequiredType().getSimpleName() : "未知",
            e.getValue());
        log.error("参数类型不匹配: {}", message);
        return Result.fail(400, message);
    }

    /**
     * 处理缺少请求头异常
     */
    @ExceptionHandler(org.springframework.web.bind.MissingRequestHeaderException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleMissingRequestHeader(org.springframework.web.bind.MissingRequestHeaderException e) {
        log.error("缺少请求头: {}", e.getHeaderName());
        return Result.fail(401, "请先登录");
    }

    /**
     * 处理JWT过期异常
     */
    @ExceptionHandler(io.jsonwebtoken.ExpiredJwtException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleExpiredJwt(io.jsonwebtoken.ExpiredJwtException e) {
        log.warn("登录已过期: {}", e.getMessage());
        return Result.fail(401, "登录已过期，请重新登录");
    }

    /**
     * 处理JWT无效异常（签名错误/格式非法等）
     */
    @ExceptionHandler(io.jsonwebtoken.JwtException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleJwtException(io.jsonwebtoken.JwtException e) {
        log.warn("登录凭证无效: {}", e.getMessage());
        return Result.fail(401, "登录凭证无效，请重新登录");
    }

    /**
     * 处理数据库唯一约束冲突
     */
    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleDuplicateKey(DuplicateKeyException e) {
        String message = "数据已存在，请检查唯一约束字段";
        String causeMessage = e.getMostSpecificCause().getMessage();
        if (causeMessage != null && causeMessage.contains("Duplicate entry")) {
            message = extractDuplicateMessage(causeMessage);
        }
        log.error("唯一约束冲突: {}", message);
        return Result.fail(400, message);
    }

    /**
     * 处理数据完整性异常
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleDataIntegrity(DataIntegrityViolationException e) {
        log.error("数据完整性异常: {}", e.getMostSpecificCause().getMessage());
        return Result.fail(400, "数据操作失败：数据不合法或违反完整性约束，请检查输入");
    }

    /**
     * 处理 SQL 语法/表结构错误（如实体字段与表列不一致导致的 Unknown column）
     */
    @ExceptionHandler(org.springframework.jdbc.BadSqlGrammarException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleBadSqlGrammar(org.springframework.jdbc.BadSqlGrammarException e) {
        log.error("SQL 语法/表结构异常: {}", e.getMostSpecificCause() != null ? e.getMostSpecificCause().getMessage() : e.getMessage(), e);
        return Result.fail(400, "数据库查询失败，可能存在字段/表结构不一致");
    }

    /**
     * 处理404异常
     */
    @ExceptionHandler(NoHandlerFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Void> handleNotFound(NoHandlerFoundException e) {
        log.error("请求路径不存在: {}", e.getRequestURL());
        return Result.fail(404, "请求路径不存在: " + e.getRequestURL());
    }

    /**
     * 处理业务状态非法（排产冲突/冻结拦截等），透传业务消息
     */
    @ExceptionHandler(IllegalStateException.class)
    public Result<Void> handleIllegalState(IllegalStateException e, HttpServletRequest request) {
        log.warn("业务状态异常: {} - {}", request.getRequestURI(), e.getMessage());
        return Result.fail(400, e.getMessage() == null ? "操作不合法" : e.getMessage());
    }

    /** 将非法枚举/字段值等参数错误映射为 400，而不是 500 */
    @ExceptionHandler(IllegalArgumentException.class)
    public Result<Void> handleIllegalArgument(IllegalArgumentException e, HttpServletRequest request,
                                               HttpServletResponse response) {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        log.warn("请求参数异常: {} - {}", request.getRequestURI(), e.getMessage());
        return Result.fail(400, "请求参数不合法");
    }

    /**
     * 处理系统异常（内部细节仅记录日志，不返回客户端，防止泄露 SQL/连接串等）
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleException(Exception e, HttpServletRequest request) {
        log.error("系统异常: {} - {}", request.getRequestURI(), e.getMessage(), e);
        return Result.fail(500, "系统内部错误，请稍后重试或联系管理员");
    }

    /**
     * 从SQL消息中提取重复数据信息
     */
    private String extractDuplicateMessage(String sqlMessage) {
        try {
            int start = sqlMessage.indexOf("'") + 1;
            int end = sqlMessage.lastIndexOf("'");
            if (start > 0 && end > start) {
                String value = sqlMessage.substring(start, end);
                return "数据 '" + value + "' 已存在";
            }
        } catch (Exception ignored) {}
        return "数据已存在，请检查唯一约束字段";
    }

    /**
     * 从SQL消息中提取字段名
     */
    private String extractFieldFromSQLMessage(String sqlMessage) {
        try {
            if (sqlMessage.contains("Field '")) {
                int start = sqlMessage.indexOf("Field '") + 7;
                int end = sqlMessage.indexOf("'", start);
                if (end > start) {
                    return sqlMessage.substring(start, end);
                }
            }
            if (sqlMessage.contains("column ")) {
                int start = sqlMessage.indexOf("column ") + 7;
                int end = sqlMessage.indexOf(" ", start);
                if (end > start) {
                    return sqlMessage.substring(start, end);
                }
            }
        } catch (Exception ignored) {}
        return "字段";
    }
}
