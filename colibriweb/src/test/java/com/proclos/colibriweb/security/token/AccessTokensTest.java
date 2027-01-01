package com.proclos.colibriweb.security.token;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AccessTokensTest {

    @Test
    void generatedKeysAreWellFormedAndDistinct() {
        String a = AccessTokens.generate();
        String b = AccessTokens.generate();
        assertTrue(a.startsWith(AccessTokens.PREFIX));
        assertEquals(AccessTokens.PREFIX.length() + AccessTokens.SECRET_LENGTH + AccessTokens.CHECKSUM_LENGTH, a.length());
        assertTrue(AccessTokens.isWellFormed(a));
        assertNotEquals(a, b);
    }

    @Test
    void aChangedCharacterFailsTheChecksum() {
        String key = AccessTokens.generate();
        int at = AccessTokens.PREFIX.length() + 5;
        char other = key.charAt(at) == 'a' ? 'b' : 'a';
        assertFalse(AccessTokens.isWellFormed(key.substring(0, at) + other + key.substring(at + 1)));
    }

    @Test
    void otherTextsAreNotKeys() {
        assertFalse(AccessTokens.isWellFormed(null));
        assertFalse(AccessTokens.isWellFormed(""));
        assertFalse(AccessTokens.isWellFormed("colibri_pat_short"));
        assertFalse(AccessTokens.isWellFormed("eyJhbGciOiJSUzI1NiJ9.e30.sig"));
        String key = AccessTokens.generate();
        assertFalse(AccessTokens.isWellFormed(key + "x"));
        assertFalse(AccessTokens.isWellFormed("ghp_" + key.substring(AccessTokens.PREFIX.length())));
    }

    @Test
    void hashIsStableHex() {
        String key = AccessTokens.generate();
        assertEquals(AccessTokens.hash(key), AccessTokens.hash(key));
        assertEquals(64, AccessTokens.hash(key).length());
        assertNotEquals(AccessTokens.hash(key), AccessTokens.hash(AccessTokens.generate()));
    }

    @Test
    void maskHidesKeysInText() {
        String key = AccessTokens.generate();
        String masked = AccessTokens.mask("Authorization: Bearer " + key + " end");
        assertFalse(masked.contains(key.substring(AccessTokens.PREFIX.length())));
        assertEquals("Authorization: Bearer colibri_pat_… end", masked);
    }

    @Test
    void displayPrefixIsTheKeysBeginning() {
        String key = AccessTokens.generate();
        assertEquals(key.substring(AccessTokens.PREFIX.length(), AccessTokens.PREFIX.length() + 8), AccessTokens.displayPrefix(key));
    }
}
