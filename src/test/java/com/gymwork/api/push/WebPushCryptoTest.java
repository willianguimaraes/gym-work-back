package com.gymwork.api.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class WebPushCryptoTest {

    /**
     * Decifra como o navegador (RFC 8291), com a chave privada do aparelho: prova que a mensagem
     * cifrada pela API é legível só por ele.
     */
    static byte[] decrypt(byte[] body, KeyPair device, byte[] authSecret) throws GeneralSecurityException {
        ByteBuffer buffer = ByteBuffer.wrap(body);
        byte[] salt = new byte[16];
        buffer.get(salt);
        int recordSize = buffer.getInt();
        byte[] serverPublic = new byte[buffer.get() & 0xff];
        buffer.get(serverPublic);
        byte[] ciphertext = new byte[buffer.remaining()];
        buffer.get(ciphertext);
        assertThat(recordSize).isEqualTo(WebPushCrypto.RECORD_SIZE);

        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(device.getPrivate());
        agreement.doPhase(WebPushCrypto.publicKey(serverPublic), true);
        byte[] devicePublic = WebPushCrypto.rawPublicKey((ECPublicKey) device.getPublic());
        byte[] keyInfo = WebPushCrypto.concat(
                "WebPush: info\0".getBytes(StandardCharsets.US_ASCII), devicePublic, serverPublic);
        byte[] ikm = WebPushCrypto.hkdf(authSecret, agreement.generateSecret(), keyInfo, 32);
        byte[] cek = WebPushCrypto.hkdf(salt, ikm, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16);
        byte[] nonce = WebPushCrypto.hkdf(salt, ikm, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] padded = cipher.doFinal(ciphertext);
        assertThat(padded[padded.length - 1]).as("delimitador do último registro").isEqualTo((byte) 2);
        return Arrays.copyOf(padded, padded.length - 1);
    }

    @Test
    void encryptsForTheDeviceOnly() throws Exception {
        KeyPair device = WebPushCrypto.newKeyPair();
        byte[] auth = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
        byte[] devicePublic = WebPushCrypto.rawPublicKey((ECPublicKey) device.getPublic());
        byte[] message = "{\"title\":\"Descanso acabou\"}".getBytes(StandardCharsets.UTF_8);

        byte[] body = WebPushCrypto.encrypt(message, devicePublic, auth);
        assertThat(decrypt(body, device, auth)).isEqualTo(message);
        // cada envio usa sal e chave efêmera novos
        assertThat(WebPushCrypto.encrypt(message, devicePublic, auth)).isNotEqualTo(body);

        byte[] otherAuth = "fedcba9876543210".getBytes(StandardCharsets.US_ASCII);
        assertThatThrownBy(() -> decrypt(body, device, otherAuth)).isInstanceOf(GeneralSecurityException.class);
    }

    /** RFC 8291, apêndice A: mesma saída byte a byte que o exemplo oficial (interoperável com os navegadores). */
    @Test
    void matchesRfc8291Example() throws Exception {
        byte[] asPublic = WebPushCrypto.fromB64(
                "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8");
        byte[] asPrivate = WebPushCrypto.fromB64("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw");
        KeyPair ephemeral = new KeyPair(WebPushCrypto.publicKey(asPublic), WebPushCrypto.privateKey(asPrivate));
        byte[] uaPublic = WebPushCrypto.fromB64(
                "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4");
        byte[] auth = WebPushCrypto.fromB64("BTBZMqHH6r4Tts7J_aSIgg");
        byte[] salt = WebPushCrypto.fromB64("DGv6ra1nlYgDCS1FRnbzlw");
        byte[] plaintext = "When I grow up, I want to be a watermelon".getBytes(StandardCharsets.US_ASCII);

        byte[] body = WebPushCrypto.encrypt(plaintext, uaPublic, auth, ephemeral, salt);

        assertThat(WebPushCrypto.b64(body)).isEqualTo(
                "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6Tlz"
                        + "AC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN");
    }

    @Test
    void signsVapidTokenWithServerKey() throws Exception {
        KeyPair server = WebPushCrypto.newKeyPair();
        String jwt = WebPushCrypto.vapidJwt(
                "https://web.push.apple.com", 1_900_000_000L, "https://gym.test", (ECPrivateKey) server.getPrivate());

        String[] parts = jwt.split("\\.");
        assertThat(parts).hasSize(3);
        assertThat(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8))
                .isEqualTo("{\"aud\":\"https://web.push.apple.com\",\"exp\":1900000000,\"sub\":\"https://gym.test\"}");
        byte[] signature = Base64.getUrlDecoder().decode(parts[2]);
        assertThat(signature).as("ES256 = R||S de 32 bytes").hasSize(64);

        Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(server.getPublic());
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(verifier.verify(signature)).isTrue();
    }

    @Test
    void convertsRawKeysBothWays() throws Exception {
        KeyPair pair = WebPushCrypto.newKeyPair();
        byte[] rawPublic = WebPushCrypto.rawPublicKey((ECPublicKey) pair.getPublic());
        byte[] rawPrivate = WebPushCrypto.rawPrivateKey((ECPrivateKey) pair.getPrivate());

        assertThat(rawPublic).hasSize(65).startsWith((byte) 4);
        assertThat(WebPushCrypto.publicKey(rawPublic).getW()).isEqualTo(((ECPublicKey) pair.getPublic()).getW());
        assertThat(WebPushCrypto.privateKey(rawPrivate).getS()).isEqualTo(((ECPrivateKey) pair.getPrivate()).getS());
        assertThat(WebPushCrypto.fromB64(WebPushCrypto.b64(rawPublic) + "=")).isEqualTo(rawPublic);
        assertThatThrownBy(() -> WebPushCrypto.publicKey(new byte[64])).isInstanceOf(GeneralSecurityException.class);
    }
}
