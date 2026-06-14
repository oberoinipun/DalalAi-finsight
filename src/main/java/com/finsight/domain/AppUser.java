package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** A registered user. Email is the login identifier. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("users")
public class AppUser {

    @Id
    private String id;

    @Indexed(unique = true)
    private String email;
    private String passwordHash;
    private String displayName;
    private String role;          // e.g. ROLE_USER
    private Instant createdAt;
}
