package com.nlhaiuy.keygen;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 本机生成 EC P-384（secp384r1）自签名证书并打包为 PKCS12 密钥库。
 *
 * 不依赖 BouncyCastle：Android 框架自带一份裁剪版 BC 在 boot classpath，
 * 应用内打包的 bcprov 同名类会被框架类遮蔽，证书构建可能运行时才失败。
 * 这里用 JCA（KeyPairGenerator / Signature / CertificateFactory / KeyStore）
 * 加手写 DER 编码组装 X.509 v3 证书，逻辑由 CI 单元测试验证
 * （生成后回读 PKCS12、校验别名/私钥/证书签名/有效期）。
 */
public final class KeyGenCore {

    public static final String CURVE = "secp384r1";
    public static final int VALIDITY_DAYS = 10000;

    public static final class Result {
        public final byte[] pkcs12;
        public final String sha256Fingerprint;

        Result(byte[] pkcs12, String sha256Fingerprint) {
            this.pkcs12 = pkcs12;
            this.sha256Fingerprint = sha256Fingerprint;
        }
    }

    private KeyGenCore() {
    }

    public static Result generate(String alias, char[] password) throws Exception {
        SecureRandom random = new SecureRandom();

        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(CURVE), random);
        KeyPair keyPair = generator.generateKeyPair();

        long now = System.currentTimeMillis();
        Date notBefore = new Date(now - 24L * 60 * 60 * 1000);
        Date notAfter = new Date(now + VALIDITY_DAYS * 24L * 60 * 60 * 1000);

        byte[] serialBytes = new byte[8];
        random.nextBytes(serialBytes);
        serialBytes[0] &= 0x7F;
        if (serialBytes[0] == 0) {
            serialBytes[0] = 1;
        }
        BigInteger serial = new BigInteger(serialBytes);

        X509Certificate certificate = selfSignedCertificate(
                alias, keyPair, serial, notBefore, notAfter);
        certificate.verify(keyPair.getPublic());

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, password);
        keyStore.setKeyEntry(alias, keyPair.getPrivate(), password,
                new Certificate[]{certificate});
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        keyStore.store(out, password);

        return new Result(out.toByteArray(), fingerprint(certificate));
    }

    private static X509Certificate selfSignedCertificate(
            String commonName, KeyPair keyPair, BigInteger serial,
            Date notBefore, Date notAfter) throws Exception {
        // ecdsa-with-SHA384，ECDSA 算法标识无参数（RFC 5758）
        byte[] algorithmId = sequence(oid(1, 2, 840, 10045, 4, 3, 3));
        byte[] name = distinguishedName(commonName);
        byte[] subjectPublicKeyInfo = keyPair.getPublic().getEncoded();

        byte[] extensions = sequence(concat(
                extension(new int[]{2, 5, 29, 19}, true,
                        sequence(new byte[0])),                       // BasicConstraints CA:false
                extension(new int[]{2, 5, 29, 15}, true,
                        tlv(0x03, new byte[]{7, (byte) 0x80})),       // KeyUsage digitalSignature
                extension(new int[]{2, 5, 29, 14}, false,
                        tlv(0x04, subjectKeyIdentifier(keyPair.getPublic())))));

        byte[] tbsCertificate = sequence(concat(
                tlv(0xA0, tlv(0x02, new byte[]{2})),                  // version v3
                tlv(0x02, serial.toByteArray()),
                algorithmId,
                name,                                                 // issuer
                sequence(concat(generalizedTime(notBefore),
                        generalizedTime(notAfter))),
                name,                                                 // subject
                subjectPublicKeyInfo,
                tlv(0xA3, extensions)));

        Signature signer = Signature.getInstance("SHA384withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(tbsCertificate);
        byte[] signature = signer.sign();

        byte[] certificate = sequence(concat(
                tbsCertificate,
                algorithmId,
                tlv(0x03, concat(new byte[]{0}, signature))));

        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        return (X509Certificate) factory.generateCertificate(
                new ByteArrayInputStream(certificate));
    }

    private static byte[] distinguishedName(String commonName) {
        byte[] attribute = sequence(concat(
                oid(2, 5, 4, 3), // CN
                tlv(0x0C, commonName.getBytes(StandardCharsets.UTF_8))));
        return sequence(tlv(0x31, attribute)); // RDNSequence { SET { attribute } }
    }

    private static byte[] extension(int[] oidArcs, boolean critical, byte[] value) {
        if (critical) {
            return sequence(concat(oid(oidArcs),
                    tlv(0x01, new byte[]{(byte) 0xFF}),
                    tlv(0x04, value)));
        }
        return sequence(concat(oid(oidArcs), tlv(0x04, value)));
    }

    /** SubjectKeyIdentifier = 公钥 BIT STRING 内容的 SHA-1。 */
    private static byte[] subjectKeyIdentifier(PublicKey publicKey) throws Exception {
        byte[] spki = publicKey.getEncoded();
        int[] cursor = {0};
        readTagAndLength(spki, cursor);          // 外层 SEQUENCE
        int algorithmStart = cursor[0];
        int algorithmLength = readTagAndLength(spki, cursor);
        cursor[0] = algorithmStart + headerLength(spki, algorithmStart) + algorithmLength;
        int bitStringLength = readTagAndLength(spki, cursor);
        int contentStart = cursor[0];
        // BIT STRING 首字节为未用位数，跳过
        byte[] keyBytes = Arrays.copyOfRange(
                spki, contentStart + 1, contentStart + bitStringLength);
        return MessageDigest.getInstance("SHA-1").digest(keyBytes);
    }

    /** 读取一个 TLV 的标签与长度，cursor 移到内容起点，返回内容长度。 */
    private static int readTagAndLength(byte[] der, int[] cursor) {
        cursor[0]++; // tag（本场景均为单字节）
        int first = der[cursor[0]++] & 0xFF;
        if (first < 0x80) {
            return first;
        }
        int count = first & 0x7F;
        int length = 0;
        for (int i = 0; i < count; i++) {
            length = (length << 8) | (der[cursor[0]++] & 0xFF);
        }
        return length;
    }

    private static int headerLength(byte[] der, int start) {
        int first = der[start + 1] & 0xFF;
        return first < 0x80 ? 2 : 2 + (first & 0x7F);
    }

    private static String fingerprint(X509Certificate certificate) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(certificate.getEncoded());
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < digest.length; i++) {
            if (i > 0) {
                builder.append(':');
            }
            builder.append(String.format(Locale.US, "%02X", digest[i]));
        }
        return builder.toString();
    }

    // ---- DER 编码 ----

    private static byte[] tlv(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        writeLength(out, content.length);
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static void writeLength(ByteArrayOutputStream out, int length) {
        if (length < 0x80) {
            out.write(length);
            return;
        }
        int bytes = 0;
        for (int value = length; value > 0; value >>= 8) {
            bytes++;
        }
        out.write(0x80 | bytes);
        for (int i = bytes - 1; i >= 0; i--) {
            out.write((length >> (8 * i)) & 0xFF);
        }
    }

    private static byte[] sequence(byte[] content) {
        return tlv(0x30, content);
    }

    private static byte[] oid(int... arcs) {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.write(arcs[0] * 40 + arcs[1]);
        for (int i = 2; i < arcs.length; i++) {
            int arc = arcs[i];
            int[] stack = new int[5];
            int depth = 0;
            stack[depth++] = arc & 0x7F;
            arc >>= 7;
            while (arc > 0) {
                stack[depth++] = 0x80 | (arc & 0x7F);
                arc >>= 7;
            }
            for (int j = depth - 1; j >= 0; j--) {
                content.write(stack[j]);
            }
        }
        return tlv(0x06, content.toByteArray());
    }

    private static byte[] generalizedTime(Date date) {
        SimpleDateFormat format =
                new SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return tlv(0x18, format.format(date).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] part : parts) {
            total += part.length;
        }
        byte[] joined = new byte[total];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, joined, offset, part.length);
            offset += part.length;
        }
        return joined;
    }
}
