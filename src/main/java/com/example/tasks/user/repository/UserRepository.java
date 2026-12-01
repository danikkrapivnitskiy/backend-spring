package com.example.tasks.user.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class UserRepository {

    private final JdbcClient jdbc;

    UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Atomic insert-or-refresh; safe when two first requests of the same user race. */
    public void upsert(String id, String displayName) {
        jdbc.sql(
                        """
                        INSERT INTO app_user (id, display_name, created_at, updated_at)
                        VALUES (:id, :name, now(), now())
                        ON CONFLICT (id) DO UPDATE SET display_name = EXCLUDED.display_name, updated_at = now()
                        """)
                .param("id", id)
                .param("name", displayName)
                .update();
    }
}
