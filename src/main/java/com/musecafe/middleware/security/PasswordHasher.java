package com.musecafe.middleware.security;

/** Hides the password hashing algorithm (UML D2). */
public interface PasswordHasher {

    String hash(String rawPassword);

    boolean matches(String rawPassword, String hashedPassword);
}
