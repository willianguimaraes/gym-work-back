package com.gymwork.api.storage;

import java.util.regex.Pattern;

/** Regras das chaves de arquivo, iguais para disco e bucket. */
final class StorageKeys {

    /** Chaves são geradas pela aplicação; mesmo assim, só caracteres seguros (sem "..", sem "\"). */
    private static final Pattern SAFE_KEY = Pattern.compile("[a-z0-9-]+(/[a-z0-9-]+)*\\.[a-z0-9]+");

    private StorageKeys() {
    }

    static String requireSafe(String key) {
        if (key == null || !SAFE_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Chave de arquivo inválida");
        }
        return key;
    }

    static String contentType(String key) {
        if (key.endsWith(".png")) {
            return "image/png";
        }
        if (key.endsWith(".webp")) {
            return "image/webp";
        }
        return "image/jpeg";
    }
}
