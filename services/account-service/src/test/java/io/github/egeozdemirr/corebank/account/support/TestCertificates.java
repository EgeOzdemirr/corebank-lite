package io.github.egeozdemirr.corebank.account.support;

import java.io.IOException;
import java.io.StringWriter;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicLong;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.openssl.jcajce.JcaPKCS8Generator;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.util.io.pem.PemObjectGenerator;

/**
 * Throwaway PKI for the gRPC tests (ADR-0013), shaped like infra/tls/generate-dev-certs.sh: a CA and a server
 * certificate for {@code localhost} signed by it, as PEM text. Generated in memory for each test JVM, so no private
 * key is ever written to the repository.
 */
public final class TestCertificates {

    private static final String SERVER_HOST = "localhost";
    private static final String SERVER_ADDRESS = "127.0.0.1";
    private static final String CURVE = "secp256r1";
    private static final String SIGNATURE_ALGORITHM = "SHA256withECDSA";
    private static final Duration VALIDITY = Duration.ofDays(1);
    private static final AtomicLong SERIAL_NUMBERS = new AtomicLong(1);

    /** The CA and server certificate the test application uses ({@link TestSecretsEnvironmentPostProcessor}). */
    public static final TestCertificates SERVICE = issue("corebank-lite test CA");

    private final String caCertificate;
    private final String serverCertificate;
    private final String serverPrivateKey;

    private TestCertificates(String caCertificate, String serverCertificate, String serverPrivateKey) {
        this.caCertificate = caCertificate;
        this.serverCertificate = serverCertificate;
        this.serverPrivateKey = serverPrivateKey;
    }

    /** A separate PKI, for a client that trusts a CA other than the server's. */
    public static TestCertificates issue(String caName) {
        try {
            KeyPair caKeys = newKeyPair();
            KeyPair serverKeys = newKeyPair();
            X500Name issuer = new X500Name("CN=" + caName);
            ContentSigner caSigner = new JcaContentSignerBuilder(SIGNATURE_ALGORITHM).build(caKeys.getPrivate());
            Instant now = Instant.now();

            X509v3CertificateBuilder ca = builder(issuer, issuer, caKeys, now);
            ca.addExtension(Extension.basicConstraints, true, new BasicConstraints(0));
            ca.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));

            X509v3CertificateBuilder server = builder(issuer, new X500Name("CN=" + SERVER_HOST), serverKeys, now);
            server.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
            server.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature));
            server.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));
            server.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(new GeneralName[] {
                new GeneralName(GeneralName.dNSName, SERVER_HOST),
                new GeneralName(GeneralName.iPAddress, SERVER_ADDRESS)}));

            return new TestCertificates(pem(ca.build(caSigner)), pem(server.build(caSigner)),
                    pem(new JcaPKCS8Generator(serverKeys.getPrivate(), null)));
        } catch (GeneralSecurityException | OperatorCreationException | IOException exception) {
            throw new IllegalStateException("Could not issue test certificates", exception);
        }
    }

    public String caCertificate() {
        return caCertificate;
    }

    public String serverCertificate() {
        return serverCertificate;
    }

    public String serverPrivateKey() {
        return serverPrivateKey;
    }

    private static KeyPair newKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(CURVE));
        return generator.generateKeyPair();
    }

    private static X509v3CertificateBuilder builder(X500Name issuer, X500Name subject, KeyPair keys, Instant now) {
        return new JcaX509v3CertificateBuilder(issuer, BigInteger.valueOf(SERIAL_NUMBERS.getAndIncrement()),
                Date.from(now.minus(VALIDITY)), Date.from(now.plus(VALIDITY)), subject, keys.getPublic());
    }

    private static String pem(X509CertificateHolder certificate) throws IOException {
        StringWriter text = new StringWriter();
        try (JcaPEMWriter writer = new JcaPEMWriter(text)) {
            writer.writeObject(certificate);
        }
        return text.toString();
    }

    private static String pem(PemObjectGenerator privateKey) throws IOException {
        StringWriter text = new StringWriter();
        try (JcaPEMWriter writer = new JcaPEMWriter(text)) {
            writer.writeObject(privateKey);
        }
        return text.toString();
    }
}
