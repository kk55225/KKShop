package shop;

import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
class Errors {
  @ExceptionHandler({
    org.springframework.web.bind.MissingRequestHeaderException.class,
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
  })
  ResponseEntity<?> invalidInput() {
    return ResponseEntity.badRequest().body(Map.of("error", "请检查请求头、参数类型和 JSON 格式"));
  }

  @ExceptionHandler(Problem.class)
  ResponseEntity<?> known(Problem e) {
    return ResponseEntity.status(e.code).body(Map.of("error", e.getMessage()));
  }

  @ExceptionHandler({
    org.springframework.dao.DataIntegrityViolationException.class,
    org.springframework.dao.ConcurrencyFailureException.class
  })
  ResponseEntity<?> conflict() {
    return ResponseEntity.status(409).body(Map.of("error", "记录冲突，请刷新后再试"));
  }

  @ExceptionHandler(org.springframework.dao.EmptyResultDataAccessException.class)
  ResponseEntity<?> missing() {
    return ResponseEntity.status(404).body(Map.of("error", "未找到记录"));
  }
}
