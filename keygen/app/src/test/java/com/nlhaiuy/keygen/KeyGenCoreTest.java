package com.nlhaiuy.keygen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.concurrent.TimeUnit;

/** CI 验证：生成 PKCS12 后回读，别名/私钥/证书/有效期/指纹都正确。 */
public class KeyGenCoreTest {

    @Test
    public void generatesLoadablePkcs12() throws Exception {
        char[] password = "test-password-123".toCharArray();
        KeyGenCore.Result result = KeyGenCore.generate("asplayer", password);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(new ByteArrayInputStream(result.pkcs12), password);

        assertTrue(keyStore.containsAlias("asplayer"));
        assertNotNull(keyStore.getKey("asplayer", password));

        X509Certificate certificate =
                (X509Certificate) keyStore.getCertificate("asplayer");
        assertNotNull(certificate);
        assertTrue(certificate.getSubjectX500Principal().getName()
                .contains("CN=asplayer"));
        assertEquals(certificate.getSubjectX500Principal(),
                certificate.getIssuerX500Principal());
        certificate.verify(certificate.getPublicKey());
        assertEquals("EC", certificate.getPublicKey().getAlgorithm());
        assertEquals("SHA384withECDSA", certificate.getSigAlgName());
        assertEquals(384, ((java.security.interfaces.ECKey)
                certificate.getPublicKey()).getParams().getCurve().getField().getFieldSize());

        long validityDays = TimeUnit.MILLISECONDS.toDays(
                certificate.getNotAfter().getTime()
                        - certificate.getNotBefore().getTime());
        // notBefore 提前 1 天 + 10000 天有效期
        assertEquals(KeyGenCore.VALIDITY_DAYS + 1, validityDays);

        assertTrue(result.sha256Fingerprint.matches(
                "([0-9A-F]{2}:){31}[0-9A-F]{2}"));
    }
}
