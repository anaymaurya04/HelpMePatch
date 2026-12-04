package com.helpmepatch.api;

import com.helpmepatch.auth.InvalidTokenException;
import com.helpmepatch.domain.Role;
import com.helpmepatch.engine.IllegalStateTransitionException;
import com.helpmepatch.engine.UndoForbiddenException;
import com.helpmepatch.engine.UndoNotPossibleException;
import com.helpmepatch.planner.PlanInvalidException;
import com.helpmepatch.shop.ShopRuntimeException;
import com.helpmepatch.web.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> api(ApiException e) {
        return body(e.status(), e.code(), e.getMessage(), e.requiredRole());
    }

    @ExceptionHandler(InvalidTokenException.class)
    ResponseEntity<ApiError> token(InvalidTokenException e) {
        return body(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
            "Invalid or expired token", null);
    }

    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<ApiError> notFound(NotFoundException e) {
        return body(HttpStatus.NOT_FOUND, "NOT_FOUND", e.getMessage(), null);
    }

    @ExceptionHandler(IllegalStateTransitionException.class)
    ResponseEntity<ApiError> state(IllegalStateTransitionException e) {
        return body(HttpStatus.CONFLICT, "WRONG_STATE", e.getMessage(), null);
    }

    @ExceptionHandler(PlanInvalidException.class)
    ResponseEntity<ApiError> planInvalid(PlanInvalidException e) {
        return body(HttpStatus.UNPROCESSABLE_ENTITY, "PLAN_INVALID", e.getMessage(), null);
    }

    @ExceptionHandler(ShopRuntimeException.class)
    ResponseEntity<ApiError> shopRuntime(ShopRuntimeException e) {
        return body(HttpStatus.SERVICE_UNAVAILABLE, "SHOP_RUNTIME",
            e.getMessage(), null);
    }

    @ExceptionHandler(UndoForbiddenException.class)
    ResponseEntity<ApiError> undo(UndoForbiddenException e) {
        return body(HttpStatus.FORBIDDEN, "FORBIDDEN",
            "Approval by " + e.requiredRole() + " required.", e.requiredRole());
    }

    @ExceptionHandler(UndoNotPossibleException.class)
    ResponseEntity<ApiError> undoNot(UndoNotPossibleException e) {
        return body(HttpStatus.CONFLICT, "NOT_COMPENSABLE", e.getMessage(), null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
            .findFirst().map(err -> err.getField() + ": " + err.getDefaultMessage())
            .orElse("Validation failed");
        return body(HttpStatus.BAD_REQUEST, "VALIDATION", message, null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> missing(NoResourceFoundException e) {
        return body(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found.", null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception e) {
        log.error("unhandled", e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "Unexpected error", null);
    }

    private ResponseEntity<ApiError> body(HttpStatus status, String code,
                                          String message, Role requiredRole) {
        return ResponseEntity.status(status).body(new ApiError(code, message,
            requiredRole == null ? null : requiredRole.name()));
    }
}
