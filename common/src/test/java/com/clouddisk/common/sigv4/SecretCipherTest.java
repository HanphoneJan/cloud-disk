package com.clouddisk.common.sigv4;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("SecretCipher — SK 的静态加密")
class SecretCipherTest {

    private final SecretCipher cipher = new SecretCipher("unit-test-master-secret");

    @Test
    @DisplayName("加密后能还原原文，且每次密文不同")
    void shouldRoundTrip() {
        String secret = "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY";
        String a = cipher.encrypt(secret);
        String b = cipher.encrypt(secret);

        assertNotEquals(secret, a);
        assertNotEquals(a, b, "IV 随机，同一明文两次密文不应相同");
        assertEquals(secret, cipher.decrypt(a));
        assertEquals(secret, cipher.decrypt(b));
    }

    @Test
    @DisplayName("换一把主密钥解不出来")
    void shouldFailWithWrongMasterKey() {
        String encrypted = cipher.encrypt("secret-value");
        SecretCipher other = new SecretCipher("another-master-secret");
        assertThrows(IllegalStateException.class, () -> other.decrypt(encrypted));
    }

    @Test
    @DisplayName("主密钥为空时直接拒绝构造")
    void shouldRejectBlankMasterKey() {
        assertThrows(IllegalStateException.class, () -> new SecretCipher(" "));
        assertThrows(IllegalStateException.class, () -> new SecretCipher(null));
    }
}
