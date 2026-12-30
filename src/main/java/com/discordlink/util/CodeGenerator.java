package com.discordlink.util;

import java.security.SecureRandom;

public final class CodeGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();

    private CodeGenerator() {
    }

    public static String generate(int length, String alphabet) {
        String chars = (alphabet == null || alphabet.isBlank())
                ? "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
                : alphabet;
        int len = Math.max(4, length);
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
        }
        return sb.toString();
    }
}
