package com.example.tasks.support;

import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.web.bind.annotation.RestController;

/** Class-level @Validated makes a proxy, so constraints raise ConstraintViolationException. */
@Validated
@TestComponent
@RestController
public class ValidatedErrorTestController {

    @GetMapping("/test/constraint")
    String constraint(@RequestParam @Min(1) int size) {
        return "ok";
    }
}
