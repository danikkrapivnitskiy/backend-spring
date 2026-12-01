package com.example.tasks.support;

import com.example.tasks.security.OwnerContext;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-only endpoints used by the security tests. */
@TestComponent
@RestController
public class SecurityTestController {

    @GetMapping("/secured/owner")
    OwnerContext owner(OwnerContext owner) {
        return owner;
    }
}
