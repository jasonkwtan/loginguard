package com.loginguard.loginguard;

final class PasswordPolicy {

    private PasswordPolicy() {}

    static boolean isValid(String password) {
        if (password == null || password.isBlank()) {
            return false;
        }
        int length = password.codePointCount(0, password.length());
        return length >= 12 && length <= 128;
    }
}
