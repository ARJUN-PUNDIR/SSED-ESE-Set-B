package edu.lab.food;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import java.math.BigDecimal;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class MenuController {
  private static final Logger log = LoggerFactory.getLogger(MenuController.class);
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  public MenuController(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper;
  }

  @PostConstruct
  public void initDb() {
    for (int attempt = 1; attempt <= 30; attempt++) {
      try {
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS menu_items (
              id INT AUTO_INCREMENT PRIMARY KEY,
              name VARCHAR(120) NOT NULL,
              price DECIMAL(10,2) NOT NULL
            )
            """);
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS orders (
              id BIGINT AUTO_INCREMENT PRIMARY KEY,
              order_code VARCHAR(64) NOT NULL,
              items_json TEXT NOT NULL,
              total_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
              created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
            )
            """);
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM menu_items", Integer.class);
        if (count != null && count == 0) {
          jdbc.update("INSERT INTO menu_items(name, price) VALUES (?, ?)", "Margherita Pizza", new BigDecimal("249.00"));
          jdbc.update("INSERT INTO menu_items(name, price) VALUES (?, ?)", "Veg Burger", new BigDecimal("129.00"));
          jdbc.update("INSERT INTO menu_items(name, price) VALUES (?, ?)", "Pasta Alfredo", new BigDecimal("199.00"));
        }
        log.info("MySQL schema initialized successfully");
        return;
      } catch (Exception e) {
        log.warn("Waiting for MySQL initialization (attempt {}/30): {}", attempt, e.getMessage());
        try {
          Thread.sleep(2000);
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
          return;
        }
      }
    }
    throw new IllegalStateException("Could not initialize MySQL tables after 30 attempts");
  }

  @GetMapping("/menu")
  public List<Map<String, Object>> menu(
      @RequestParam(name = "delayMs", required = false, defaultValue = "0") long delayMs)
      throws InterruptedException {
    if (delayMs > 0) {
      Thread.sleep(Math.min(delayMs, 5000));
    }
    return jdbc.queryForList("SELECT id, name, price FROM menu_items ORDER BY id");
  }

  @GetMapping("/orders")
  public List<Map<String, Object>> orders() {
    return jdbc.queryForList(
        "SELECT id, order_code AS orderId, items_json AS itemsJson, total_amount AS totalAmount, created_at AS createdAt FROM orders ORDER BY id DESC LIMIT 25");
  }

  @PostMapping("/orders")
  public Map<String, Object> order(@RequestBody Map<String, Object> body) throws Exception {
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items =
        (List<Map<String, Object>>) body.getOrDefault("items", List.of());
    String orderId = "FOOD-" + System.currentTimeMillis();
    BigDecimal total = BigDecimal.ZERO;
    for (Map<String, Object> item : items) {
      Object p = item.get("price");
      if (p != null) {
        total = total.add(new BigDecimal(String.valueOf(p)));
      }
    }
    jdbc.update(
        "INSERT INTO orders(order_code, items_json, total_amount) VALUES (?, ?, ?)",
        orderId,
        mapper.writeValueAsString(items),
        total);
    return Map.of("message", "Demo order received", "orderId", orderId, "items", items);
  }

  @GetMapping("/simulate-error")
  public ResponseEntity<Map<String, String>> simulateError() {
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
        .body(Map.of("error", "Simulated 500 error for monitoring verification"));
  }

  @GetMapping("/health")
  public ResponseEntity<Map<String, String>> health() {
    try {
      jdbc.queryForObject("SELECT 1", Integer.class);
      return ResponseEntity.ok(Map.of("status", "ok", "database", "up"));
    } catch (Exception e) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("status", "degraded", "error", e.getMessage()));
    }
  }
}

@RestController
class HealthController {
  private final JdbcTemplate jdbc;

  HealthController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping("/health")
  public ResponseEntity<Map<String, String>> health() {
    try {
      jdbc.queryForObject("SELECT 1", Integer.class);
      return ResponseEntity.ok(Map.of("status", "ok", "database", "up"));
    } catch (Exception e) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("status", "degraded", "error", e.getMessage()));
    }
  }
}
