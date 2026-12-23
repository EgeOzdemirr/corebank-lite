package io.github.egeozdemirr.corebank.e2e.support;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Logs in through the management panel's client the way a browser does (ADR-0020): an authorization request with a
 * PKCE S256 challenge, the realm's login form, and the code from the redirect exchanged at the token endpoint. Every
 * sign-in is a fresh browser with its own cookies and verifier.
 */
public final class PanelLogin {

    public static final String CLIENT_ID = "corebank-panel";

    private static final String REDIRECT_URI = CorebankEnvironment.PANEL_URL + "/";
    private static final Pattern FORM_ACTION = Pattern.compile("<form[^>]*action=\"([^\"]+)\"");
    private static final Pattern CODE_PARAMETER = Pattern.compile("[?&]code=([^&]+)");
    private static final int VERIFIER_BYTES = 48;
    private static final int HTTP_OK = 200;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private final CorebankEnvironment environment;
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final SecureRandom random = new SecureRandom();

    public PanelLogin(CorebankEnvironment environment) {
        this.environment = environment;
    }

    /** What the login form answered: the code of the redirect back to the panel, or the page Keycloak showed. */
    public record SignIn(int status, Optional<String> code, String verifier, String page) {

    }

    /** The token endpoint's answer. */
    public record TokenAnswer(int status, JsonNode body) {

        public String accessToken() {
            return body.path("access_token").asString();
        }

        public String refreshToken() {
            return body.path("refresh_token").asString();
        }

        public String error() {
            return body.path("error").asString();
        }
    }

    public SignIn signIn(String username) {
        Browser browser = new Browser();
        String verifier = verifier();
        HttpResponse<String> loginPage = browser.send(get(authorizationRequest(REDIRECT_URI, challengeOf(verifier))));
        Matcher action = FORM_ACTION.matcher(loginPage.body());
        if (loginPage.statusCode() != HTTP_OK || !action.find()) {
            return new SignIn(loginPage.statusCode(), Optional.empty(), verifier, loginPage.body());
        }
        String formAction = environment.reachableFromTests(action.group(1).replace("&amp;", "&"));
        HttpResponse<String> answer = browser.send(post(formAction, Map.of("username", username,
                "password", environment.passwordOf(username), "credentialId", "")));
        Optional<String> code = answer.headers().firstValue("Location")
                .filter(location -> location.startsWith(REDIRECT_URI))
                .map(CODE_PARAMETER::matcher).filter(Matcher::find).map(matcher -> matcher.group(1));
        return new SignIn(answer.statusCode(), code, verifier, answer.body());
    }

    public TokenAnswer redeem(SignIn signIn) {
        return token(Map.of("grant_type", "authorization_code", "client_id", CLIENT_ID, "redirect_uri", REDIRECT_URI,
                "code", signIn.code().orElseThrow(), "code_verifier", signIn.verifier()));
    }

    /** Without the verifier, as someone who intercepted the code but not the browser's secret would try. */
    public TokenAnswer redeemWithoutVerifier(SignIn signIn) {
        return token(Map.of("grant_type", "authorization_code", "client_id", CLIENT_ID, "redirect_uri", REDIRECT_URI,
                "code", signIn.code().orElseThrow()));
    }

    public TokenAnswer refresh(String refreshToken) {
        return token(Map.of("grant_type", "refresh_token", "client_id", CLIENT_ID, "refresh_token", refreshToken));
    }

    /** The password grant, which only the command-line client allows (ADR-0012). */
    public TokenAnswer passwordGrant(String username) {
        return token(Map.of("grant_type", "password", "client_id", CLIENT_ID, "username", username,
                "password", environment.passwordOf(username)));
    }

    /** The status of an otherwise valid authorization request that asks Keycloak to redirect elsewhere. */
    public int authorizationStatusFor(String redirectUri) {
        return new Browser().send(get(authorizationRequest(redirectUri, challengeOf(verifier())))).statusCode();
    }

    /** The claims of an access token, read without checking the signature: the services check it. */
    public JsonNode claimsOf(String accessToken) {
        return jsonMapper.readTree(Base64.getUrlDecoder().decode(accessToken.split("\\.")[1]));
    }

    private String authorizationRequest(String redirectUri, String challenge) {
        return environment.openIdConnectEndpoint("auth") + "?" + form(Map.of("client_id", CLIENT_ID,
                "redirect_uri", redirectUri, "response_type", "code", "scope", "openid",
                "state", UUID.randomUUID().toString(), "code_challenge", challenge, "code_challenge_method", "S256"));
    }

    private TokenAnswer token(Map<String, String> fields) {
        HttpResponse<String> response = new Browser().send(post(environment.tokenEndpoint(), fields));
        return new TokenAnswer(response.statusCode(), jsonMapper.readTree(response.body()));
    }

    private String verifier() {
        byte[] secret = new byte[VERIFIER_BYTES];
        random.nextBytes(secret);
        return BASE64_URL.encodeToString(secret);
    }

    private static String challengeOf(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return BASE64_URL.encodeToString(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", exception);
        }
    }

    private static HttpRequest.Builder get(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT).GET();
    }

    private static HttpRequest.Builder post(String url, Map<String, String> fields) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form(fields)));
    }

    private static String form(Map<String, String> fields) {
        return fields.entrySet().stream()
                .map(field -> field.getKey() + "=" + URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    /**
     * Keeps Keycloak's cookies between the login page and the form. Java's cookie manager would drop them: Keycloak
     * marks them Secure, and the tests reach it over plain HTTP.
     */
    private final class Browser {

        private final Map<String, String> cookies = new LinkedHashMap<>();

        HttpResponse<String> send(HttpRequest.Builder request) {
            if (!cookies.isEmpty()) {
                request.header("Cookie", cookies.entrySet().stream()
                        .map(cookie -> cookie.getKey() + "=" + cookie.getValue()).collect(Collectors.joining("; ")));
            }
            try {
                HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
                response.headers().allValues("Set-Cookie").forEach(this::remember);
                return response;
            } catch (IOException exception) {
                throw new IllegalStateException("Request to Keycloak failed", exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while calling Keycloak", exception);
            }
        }

        private void remember(String setCookie) {
            String nameAndValue = setCookie.split(";", 2)[0];
            int separator = nameAndValue.indexOf('=');
            cookies.put(nameAndValue.substring(0, separator), nameAndValue.substring(separator + 1));
        }
    }
}
