package com.musecafe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Milestone 3 F1: the website is served by Spring Boot from {@code src/main/resources/static/} on the same origin as
 * the API (real Tomcat on a random port, isolated test database).
 * <p>
 * Besides content types, it follows every local reference — {@code href}/{@code src} in the HTML, {@code @import} in
 * the CSS and {@code import … from} in the JavaScript modules — and requires each one to resolve, so a renamed or
 * missing file fails the build rather than the browser.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StaticFrontendTest {

    private static final Path STATIC_ROOT = Path.of("src/main/resources/static");
    private static final List<String> PAGES = List.of("/", "/index.html", "/login.html", "/dashboard.html", "/menu.html",
            "/cart.html", "/checkout.html", "/order.html", "/orders.html", "/styleguide.html");
    private static final List<String> PROTECTED_PAGES = List.of("/dashboard.html", "/cart.html", "/checkout.html",
            "/order.html", "/orders.html");

    private static final Pattern HTML_REF = Pattern.compile("(?:href|src)=\"(/[^\"#?]*)");
    private static final Pattern CSS_IMPORT = Pattern.compile("@import\\s+url\\(\"([^\"]+)\"\\)");
    private static final Pattern JS_IMPORT = Pattern.compile("(?m)^\\s*(?:import|export)\\b[^;]*?from\\s+\"([^\"]+)\"");

    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();

    @LocalServerPort
    private int port;

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private String contentType(HttpResponse<?> response) {
        return response.headers().firstValue("Content-Type").orElse("");
    }

    @Test
    void landingPageIsServedAtTheRoot() throws Exception {
        HttpResponse<String> response = get("/");
        assertEquals(200, response.statusCode());
        assertTrue(contentType(response).startsWith("text/html"), contentType(response));
        assertTrue(response.body().contains("<title>Muse Café"), "branded title");
        assertTrue(response.body().contains("/js/pages/home.js"), "loads the landing-page module");
        assertTrue(response.body().contains("id=\"menu-preview\""), "has the live menu preview region");
    }

    @Test
    void everyPageIsServedAsHtmlWithTheSharedShell() throws Exception {
        for (String page : PAGES) {
            HttpResponse<String> response = get(page);
            assertEquals(200, response.statusCode(), page);
            assertTrue(contentType(response).startsWith("text/html"), page + " " + contentType(response));
            String body = response.body();
            assertTrue(body.contains("<meta name=\"viewport\""), page + " is responsive");
            assertTrue(body.contains("href=\"/css/main.css\""), page + " links the shared stylesheet");
            assertTrue(body.contains("type=\"module\""), page + " loads an ES module");
            assertTrue(body.contains("id=\"site-header\"") && body.contains("id=\"site-footer\""), page + " shell slots");
            assertTrue(body.contains("<main id=\"main\""), page + " skip-link target");
            assertEquals(PROTECTED_PAGES.contains(page), body.contains("data-auth=\"required\""), page + " auth marker");
        }
    }

    @Test
    void loginPageHasAccessibleSignInAndRegistrationForms() throws Exception {
        String body = get("/login.html").body();
        assertTrue(body.contains("/js/pages/login.js"), "loads the login module");
        assertTrue(body.contains("id=\"login-form\"") && body.contains("id=\"register-form\""), "both forms");
        assertTrue(body.contains("role=\"tablist\"") && body.contains("role=\"tabpanel\""), "tabs pattern");
        assertTrue(body.contains("autocomplete=\"current-password\""), "sign-in password autocomplete");
        assertTrue(body.contains("autocomplete=\"new-password\""), "registration password autocomplete");
        assertTrue(body.contains("data-password-toggle"), "password visibility toggles");
        for (String id : List.of("login-email", "login-password", "register-first-name", "register-last-name",
                "register-email", "register-phone", "register-password", "register-confirm-password")) {
            assertTrue(body.contains("<label class=\"field__label\" for=\"" + id + "\""), id + " has a label");
            assertTrue(body.contains("id=\"" + id + "-error\""), id + " has an error slot");
        }
        assertFalse(body.contains("data-auth=\"required\""), "the login page is public");
    }

    @Test
    void dashboardIsProtectedAndHiddenUntilTheSessionIsChecked() throws Exception {
        String body = get("/dashboard.html").body();
        assertTrue(body.contains("/js/pages/dashboard.js"), "loads the dashboard module");
        assertTrue(body.contains("data-auth=\"required\""), "protected");
        String layoutCss = get("/css/layout.css").body();
        assertTrue(layoutCss.contains("body[data-auth=\"required\"]:not([data-auth-checked]) .site-main"),
                "protected content is hidden until layout.js has checked the session");
    }

    @Test
    void menuPageIsPublicAndHasFilterAndAnnouncementRegions() throws Exception {
        String body = get("/menu.html").body();
        assertTrue(body.contains("/js/pages/menu.js"), "loads the menu module");
        assertFalse(body.contains("data-auth=\"required\""), "the menu is public");
        assertTrue(body.contains("id=\"menu-filters\"") && body.contains("id=\"menu-content\""), "filter and content slots");
        assertTrue(body.contains("id=\"menu-summary\" class=\"visually-hidden\" role=\"status\""), "filter changes are announced");
        assertTrue(body.contains("id=\"menu-cart-status\" class=\"menu__cart-status\" aria-live=\"polite\""),
                "add-to-cart results are announced");
    }

    @Test
    void cartPageIsProtectedWithAnnouncementsAndAClearConfirmation() throws Exception {
        String body = get("/cart.html").body();
        assertTrue(body.contains("/js/pages/cart.js"), "loads the cart module");
        assertTrue(body.contains("data-auth=\"required\""), "the cart needs a session");
        assertTrue(body.contains("id=\"cart-status\" class=\"cart__status\" aria-live=\"polite\""), "changes are announced");
        assertTrue(body.contains("<dialog id=\"clear-dialog\""), "clearing the cart is confirmed in a dialog");
        assertTrue(body.contains("value=\"cancel\" autofocus"), "the safe choice has focus when the dialog opens");
    }

    @Test
    void checkoutAndOrderPagesAreProtectedWithLiveRegions() throws Exception {
        String checkout = get("/checkout.html").body();
        assertTrue(checkout.contains("/js/pages/checkout.js") && checkout.contains("data-auth=\"required\""), "checkout");
        assertTrue(checkout.contains("id=\"checkout-status\" class=\"checkout__status\" aria-live=\"polite\""), "checkout announcements");
        String order = get("/order.html").body();
        assertTrue(order.contains("/js/pages/order.js") && order.contains("data-auth=\"required\""), "order page");
        assertTrue(order.contains("id=\"order-status\" class=\"order__status\" aria-live=\"polite\""), "payment outcome announcements");
    }

    @Test
    void noPageOrScriptAsksForCardNumbers() throws Exception {
        try (Stream<Path> files = Files.walk(STATIC_ROOT)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".html") || f.toString().endsWith(".js")).toList()) {
                String text = Files.readString(file).toLowerCase();
                assertFalse(text.contains("cc-number") || text.contains("cc-csc") || text.contains("cc-exp"),
                        file + " must not contain card-number fields: payments use demonstration tokens only");
            }
        }
        String payment = get("/js/ui/payment.js").body();
        assertFalse(payment.contains("type: \"text\"") || payment.contains("type=\"text\""), "the payment selector has no free-text field");
    }

    @Test
    void orderHistoryPageIsProtectedWithAnnouncements() throws Exception {
        String body = get("/orders.html").body();
        assertTrue(body.contains("/js/pages/orders.js"), "loads the order history module");
        assertTrue(body.contains("data-auth=\"required\""), "order history needs a session");
        assertTrue(body.contains("id=\"orders-status\" class=\"visually-hidden\" aria-live=\"polite\""),
                "loading, results and errors are announced");
        assertFalse(body.contains("placeholder.js"), "no longer a placeholder");
    }

    @Test
    void stylesheetsScriptsAndAssetsHaveTheRightContentTypes() throws Exception {
        assertContentType("/css/main.css", "text/css");
        assertContentType("/js/api.js", "javascript");
        assertContentType("/js/layout.js", "javascript");
        assertContentType("/assets/logo.svg", "image/svg+xml");
    }

    private void assertContentType(String path, String expected) throws Exception {
        HttpResponse<String> response = get(path);
        assertEquals(200, response.statusCode(), path);
        assertTrue(contentType(response).contains(expected), path + " " + contentType(response));
    }

    @Test
    void everyLocalReferenceResolves() throws Exception {
        List<String> missing = new ArrayList<>();
        Set<String> checked = new LinkedHashSet<>();
        try (Stream<Path> files = Files.walk(STATIC_ROOT)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String name = file.getFileName().toString();
                String text = Files.readString(file);
                String servedPath = "/" + STATIC_ROOT.relativize(file).toString().replace('\\', '/');
                List<String> refs = new ArrayList<>();
                if (name.endsWith(".html")) {
                    collect(HTML_REF, text, refs);
                } else if (name.endsWith(".css")) {
                    collect(CSS_IMPORT, text, refs).replaceAll(ref -> resolve(servedPath, ref));
                } else if (name.endsWith(".js")) {
                    collect(JS_IMPORT, text, refs).replaceAll(ref -> resolve(servedPath, ref));
                }
                for (String ref : refs) {
                    if (checked.add(ref) && get(ref).statusCode() != 200) {
                        missing.add(servedPath + " -> " + ref);
                    }
                }
            }
        }
        assertFalse(checked.isEmpty(), "found references to check");
        assertTrue(missing.isEmpty(), "unresolved references: " + missing);
    }

    private static List<String> collect(Pattern pattern, String text, List<String> into) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            into.add(matcher.group(1));
        }
        return into;
    }

    private static String resolve(String fromPath, String ref) {
        return URI.create("http://x" + fromPath).resolve(ref).getPath();
    }

    @Test
    void theApiStillAnswersAlongsideTheWebsite() throws Exception {
        HttpResponse<String> menu = get("/api/menu");
        assertEquals(200, menu.statusCode());
        assertTrue(contentType(menu).startsWith("application/json"));
        assertTrue(menu.body().startsWith("{\"data\":"), menu.body());

        HttpResponse<String> me = get("/api/me");
        assertEquals(401, me.statusCode(), "protected endpoints still require a token");
        assertTrue(me.body().contains("\"error\""));

        assertEquals(200, get("/health").statusCode());
    }

    @Test
    void unknownPathsAreStillNotFound() throws Exception {
        assertEquals(404, get("/no-such-page.html").statusCode());
        assertEquals(404, get("/api/no-such-endpoint").statusCode());
    }
}
