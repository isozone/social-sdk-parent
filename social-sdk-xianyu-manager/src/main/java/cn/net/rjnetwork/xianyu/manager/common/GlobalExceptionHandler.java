package cn.net.rjnetwork.xianyu.manager.common;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * 全局异常处理器
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleBadRequest(IllegalArgumentException e) {
        logger.warn("Bad Request: {}", e.getMessage());
        return ApiResponse.fail("INVALID_ARGUMENT", e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleValidationExceptions(MethodArgumentNotValidException e) {
        String errors = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining(", "));
        return ApiResponse.fail("VALIDATION_ERROR", errors);
    }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ApiResponse<Void> handleAccessDenied(AccessDeniedException e) {
        logger.warn("Access Denied: {}", e.getMessage());
        return ApiResponse.fail("ACCESS_DENIED", "Access denied");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleMissingParam(MissingServletRequestParameterException e) {
        logger.warn("Missing request parameter: {}", e.getParameterName());
        return ApiResponse.fail("MISSING_PARAMETER", "缺少必填参数: " + e.getParameterName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        logger.warn("Argument type mismatch: {} = {}", e.getName(), e.getValue());
        return ApiResponse.fail("INVALID_ARGUMENT", "参数类型错误: " + e.getName());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public ApiResponse<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        logger.warn("Method not allowed: {}", e.getMessage());
        return ApiResponse.fail("METHOD_NOT_ALLOWED", "请求方法不支持: " + e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleUnreadable(HttpMessageNotReadableException e) {
        logger.warn("Unreadable request body: {}", e.getMostSpecificCause().getMessage());
        return ApiResponse.fail("INVALID_BODY", "请求体解析失败");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public Object handleNoResourceFound(NoResourceFoundException e, HttpServletRequest request) {
        // Spring 6.x 静态资源处理器找不到文件时抛 NoResourceFoundException（而非走 /error），
        // 若直接落到底部 Exception 兜底会返回 500 INTERNAL_ERROR。
        // 这里复刻 SpaErrorController 的判定：无扩展名、非接口前缀的路径视为 SPA 前端路由，
        // 刷新时转发回 index.html 交给 Vue Router 接管；其余（API/真实资源 404）返回 JSON 404。
        String uri = request.getRequestURI();
        boolean isSpaRoute = uri != null
                && !uri.startsWith("/api")
                && !uri.startsWith("/openapi")
                && !uri.startsWith("/ws")
                && !uri.startsWith("/v3")
                && !uri.startsWith("/swagger-ui")
                && !uri.contains(".");

        if (isSpaRoute) {
            return new ModelAndView("forward:/index.html");
        }
        // 互联网扫描器频繁探测 /.env /info.php /cgi-bin/* 等路径，WARN 会淹没真实告警，降为 DEBUG
        logger.debug("Resource not found: {}", uri);
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.fail("NOT_FOUND", "Resource not found: " + uri));
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ApiResponse<Void> handleGeneralException(Exception e) {
        logger.error("Unexpected error", e);
        // 透传真实异常 message，避免用户只看到 "An unexpected error occurred" 无法定位根因
        String msg = e.getMessage() != null && !e.getMessage().isBlank() ? e.getMessage() : e.getClass().getSimpleName();
        return ApiResponse.fail("INTERNAL_ERROR", msg);
    }
}
