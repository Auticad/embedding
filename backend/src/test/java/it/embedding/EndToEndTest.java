package it.embedding;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test end-to-end con un client HTTP reale: sessione a cookie, CSRF, upload con anteprima, ingestione, chat in
 * streaming, controllo di accesso tra i due utenti, mappa 3D. Usa il profilo "fake" (nessuna chiamata a OpenAI).
 * Database: EMBEDDING_TEST_JDBC_URL (+ EMBEDDING_TEST_DB_USER/PASSWORD) oppure un container pgvector via Testcontainers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"fake", "test"})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EndToEndTest {

    private static org.testcontainers.postgresql.PostgreSQLContainer container;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry r) {
        // i test presuppongono Qdrant spento: si punta a una porta senza servizio, cosi' il risultato
        // non dipende dallo stack Docker eventualmente acceso sul computer (Qdrant su localhost:6333)
        r.add("app.qdrant.base-url", () -> "http://localhost:1");
        String url = System.getenv("EMBEDDING_TEST_JDBC_URL");
        if (url != null && !url.isBlank()) {
            r.add("spring.datasource.url", () -> url);
            r.add("spring.datasource.username", () -> System.getenv().getOrDefault("EMBEDDING_TEST_DB_USER", "postgres"));
            r.add("spring.datasource.password", () -> System.getenv().getOrDefault("EMBEDDING_TEST_DB_PASSWORD", "postgres"));
        } else {
            container = new org.testcontainers.postgresql.PostgreSQLContainer(
                    org.testcontainers.utility.DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));
            container.start();
            r.add("spring.datasource.url", container::getJdbcUrl);
            r.add("spring.datasource.username", container::getUsername);
            r.add("spring.datasource.password", container::getPassword);
        }
    }

    @LocalServerPort
    int port;

    static final JsonMapper JSON = JsonMapper.builder().build();

    static final String REACT_HTML = """
            <html><body>
            <h1>Introduzione a React</h1>
            <h2>Componenti e props</h2>
            <p>In React un componente e' una funzione che restituisce JSX. Le props sono i parametri passati al componente
            dal componente padre e non devono essere modificate dal componente figlio.</p>
            <h2>Stato con useState</h2>
            <p>L'hook useState permette a un componente funzionale di mantenere uno stato locale. Quando lo stato cambia,
            React esegue di nuovo il rendering del componente e aggiorna il DOM in modo efficiente.</p>
            </body></html>""";

    static final String CSS_HTML = """
            <html><body>
            <h1>Layout CSS moderni</h1>
            <h2>Flexbox</h2>
            <p>Flexbox e' un modello di layout monodimensionale: dispone gli elementi in riga o in colonna con
            justify-content e align-items per allineare e distribuire lo spazio disponibile.</p>
            <h2>Grid</h2>
            <p>CSS Grid e' un modello bidimensionale con righe e colonne definite da grid-template-columns e
            grid-template-rows, adatto ai layout complessi di intere pagine.</p>
            </body></html>""";

    static class Session {
        final CookieManager cookies = new CookieManager();
        final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(5)).build();
        String base;

        Session(int port) {
            this.base = "http://localhost:" + port;
        }

        String xsrf() {
            return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("XSRF-TOKEN"))
                    .map(java.net.HttpCookie::getValue).findFirst().orElse("");
        }

        HttpResponse<String> get(String path) throws Exception {
            return http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> postForm(String path, Map<String, String> form) throws Exception {
            StringBuilder sb = new StringBuilder();
            form.forEach((k, v) -> sb.append(sb.length() > 0 ? "&" : "").append(URLEncoder.encode(k, StandardCharsets.UTF_8))
                    .append('=').append(URLEncoder.encode(v, StandardCharsets.UTF_8)));
            return http.send(HttpRequest.newBuilder(URI.create(base + path))
                    .header("Content-Type", "application/x-www-form-urlencoded").header("X-XSRF-TOKEN", xsrf())
                    .POST(HttpRequest.BodyPublishers.ofString(sb.toString())).build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> postJson(String path, String body) throws Exception {
            return http.send(HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json")
                    .header("X-XSRF-TOKEN", xsrf()).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> send(String method, String path) throws Exception {
            return http.send(HttpRequest.newBuilder(URI.create(base + path)).header("X-XSRF-TOKEN", xsrf())
                    .method(method, HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> upload(String path, String filename, String contentType, byte[] data) throws Exception {
            String boundary = "----b" + UUID.randomUUID();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                    + "\"\r\nContent-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(data);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return http.send(HttpRequest.newBuilder(URI.create(base + path))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary).header("X-XSRF-TOKEN", xsrf())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        }

        boolean login(String user, String pw) throws Exception {
            get("/api/auth/me");
            return postForm("/api/auth/login", Map.of("username", user, "password", pw)).statusCode() == 200;
        }

        record Sse(String event, String data) {
        }

        List<Sse> chat(UUID sessionId, String message) throws Exception {
            String body = JSON.writeValueAsString(Map.of("message", message)).replace("}",
                    sessionId == null ? "}" : ",\"sessionId\":\"" + sessionId + "\"}");
            var resp = http.send(HttpRequest.newBuilder(URI.create(base + "/api/chat/stream"))
                    .header("Content-Type", "application/json").header("Accept", "text/event-stream").header("X-XSRF-TOKEN", xsrf())
                    .timeout(Duration.ofSeconds(60)).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(resp.statusCode()).as(resp.body()).isEqualTo(200);
            List<Sse> events = new ArrayList<>();
            String ev = null;
            StringBuilder data = new StringBuilder();
            for (String line : resp.body().split("\n", -1)) {
                if (line.startsWith("event:")) {
                    ev = line.substring(6).strip();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring(5).strip());
                } else if (line.isBlank() && ev != null) {
                    events.add(new Sse(ev, data.toString()));
                    ev = null;
                    data.setLength(0);
                }
            }
            return events;
        }
    }

    static Session admin;
    static Session user;
    static String reactDocId;
    static String cssDocId;
    static String reactChunkId;

    @Test
    @Order(1)
    void autenticazione() throws Exception {
        Session s = new Session(port);
        assertThat(s.get("/api/auth/me").statusCode()).isEqualTo(401);
        assertThat(s.get("/api/documents").statusCode()).isEqualTo(401);
        assertThat(s.login("admin", "sbagliata")).isFalse();
        admin = new Session(port);
        assertThat(admin.login("admin", "admin-test-pw")).isTrue();
        assertThat(JSON.readTree(admin.get("/api/auth/me").body()).path("role").asString()).isEqualTo("ADMIN");
        user = new Session(port);
        assertThat(user.login("user", "user-test-pw")).isTrue();
        // senza token CSRF la scrittura e' rifiutata
        var noCsrf = admin.http.send(HttpRequest.newBuilder(URI.create(admin.base + "/api/chat/stream"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"message\":\"x\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(noCsrf.statusCode()).isEqualTo(403);
        // l'utente normale non accede all'area admin
        assertThat(user.get("/api/admin/vector/status").statusCode()).isEqualTo(403);
        assertThat(admin.get("/api/admin/vector/status").statusCode()).isEqualTo(200);
    }

    @Test
    @Order(2)
    void uploadConAnteprimaEIngestione() throws Exception {
        var staged = admin.upload("/api/documents/stage", "L9. React.html", "text/html", REACT_HTML.getBytes(StandardCharsets.UTF_8));
        assertThat(staged.statusCode()).as(staged.body()).isEqualTo(200);
        JsonNode preview = JSON.readTree(staged.body());
        reactDocId = preview.path("id").asString();
        assertThat(preview.path("estimatedChunks").asInt()).isGreaterThan(0);
        assertThat(preview.path("outline").size()).isGreaterThan(0);
        assertThat(preview.path("firstChunks").size()).isGreaterThan(0);

        // ricaricare lo stesso contenuto prima della conferma sostituisce l'anteprima abbandonata (nuovo id, vecchio scartato)
        var again = admin.upload("/api/documents/stage", "L9. React.html", "text/html", REACT_HTML.getBytes(StandardCharsets.UTF_8));
        assertThat(again.statusCode()).as(again.body()).isEqualTo(200);
        String newId = JSON.readTree(again.body()).path("id").asString();
        assertThat(newId).isNotEqualTo(reactDocId);
        reactDocId = newId;

        // prima della conferma non esistono chunk
        assertThat(admin.get("/api/documents/" + reactDocId + "/chunks").body()).isEqualTo("[]");

        assertThat(admin.postJson("/api/documents/" + reactDocId + "/confirm", "{}").statusCode()).isEqualTo(202);
        cssDocId = JSON.readTree(admin.upload("/api/documents/stage", "L3. Layout CSS.html", "text/html",
                CSS_HTML.getBytes(StandardCharsets.UTF_8)).body()).path("id").asString();
        assertThat(admin.postJson("/api/documents/" + cssDocId + "/confirm", "{}").statusCode()).isEqualTo(202);

        waitReady(reactDocId);
        waitReady(cssDocId);
        // un duplicato di un documento gia' indicizzato viene rifiutato
        var dup = admin.upload("/api/documents/stage", "react-copia2.html", "text/html", REACT_HTML.getBytes(StandardCharsets.UTF_8));
        assertThat(dup.statusCode()).isEqualTo(409);
        JsonNode chunks = JSON.readTree(admin.get("/api/documents/" + reactDocId + "/chunks").body());
        assertThat(chunks.size()).isGreaterThan(0);
        reactChunkId = chunks.get(0).path("id").asString();
    }

    private void waitReady(String id) throws Exception {
        for (int i = 0; i < 120; i++) {
            for (JsonNode d : JSON.readTree(admin.get("/api/documents").body())) {
                if (d.path("id").asString().equals(id)) {
                    String st = d.path("status").asString();
                    if (st.equals("READY")) {
                        return;
                    }
                    assertThat(st).as(d.toString()).isNotEqualTo("FAILED");
                }
            }
            Thread.sleep(500);
        }
        throw new AssertionError("Documento non pronto: " + id);
    }

    @Test
    @Order(3)
    void chatCitaLaFonteGiusta() throws Exception {
        var events = admin.chat(null, "Come si gestisce lo stato con useState in React?");
        assertThat(events.stream().map(Session.Sse::event)).as(events.toString()).contains("session", "title", "token", "card", "done");
        JsonNode card = JSON.readTree(events.stream().filter(e -> e.event().equals("card")).findFirst().orElseThrow().data());
        assertThat(card.path("title").asString()).isNotBlank();
        assertThat(card.path("externalSources").size()).isZero();
        assertThat(card.path("internalSources").size()).isGreaterThan(0);
        assertThat(card.path("internalSources").get(0).path("filename").asString()).isEqualTo("L9. React.html");
        // la risposta e' Markdown (qui l'elenco puntato con grassetto del modello demo) e non e' avvolta in un blocco di codice
        String answer = card.path("answer").asString();
        assertThat(answer).contains("**").contains("\n- [");
        assertThat(answer.trim()).doesNotStartWith("```");
        // la sessione e' salvata con la card
        UUID sid = UUID.fromString(JSON.readTree(events.get(0).data()).path("sessionId").asString());
        JsonNode msgs = JSON.readTree(admin.get("/api/chat/sessions/" + sid + "/messages").body());
        assertThat(msgs.size()).isEqualTo(2);
        assertThat(msgs.get(1).path("card").path("internalSources").size()).isGreaterThan(0);

        var css = admin.chat(null, "Quando conviene usare CSS Grid rispetto a Flexbox?");
        JsonNode card2 = JSON.readTree(css.stream().filter(e -> e.event().equals("card")).findFirst().orElseThrow().data());
        assertThat(card2.path("internalSources").get(0).path("filename").asString()).isEqualTo("L3. Layout CSS.html");
    }

    @Test
    @Order(4)
    void controlloAccessoTraUtenti() throws Exception {
        // l'altro utente non vede documenti, chunk, sessioni, e la chat non trova nulla
        assertThat(user.get("/api/documents").body()).isEqualTo("[]");
        assertThat(user.get("/api/chunks/" + reactChunkId).statusCode()).isEqualTo(404);
        assertThat(user.get("/api/documents/" + reactDocId + "/chunks").statusCode()).isEqualTo(404);
        assertThat(user.send("DELETE", "/api/documents/" + reactDocId).statusCode()).isEqualTo(404);
        var events = user.chat(null, "Come si gestisce lo stato con useState in React?");
        JsonNode card = JSON.readTree(events.stream().filter(e -> e.event().equals("card")).findFirst().orElseThrow().data());
        assertThat(card.path("internalSources").size()).isZero();
        assertThat(card.path("grounded").asBoolean()).isFalse();
        // il proprietario invece apre il chunk
        assertThat(admin.get("/api/chunks/" + reactChunkId).statusCode()).isEqualTo(200);
        // la mappa dell'altro utente e' vuota
        assertThat(JSON.readTree(user.get("/api/map").body()).path("nodes").size()).isZero();
    }

    @Test
    @Order(5)
    void mappa3d() throws Exception {
        JsonNode map = JSON.readTree(admin.get("/api/map?k=3").body());
        assertThat(map.path("nodes").size()).isGreaterThan(1);
        assertThat(map.path("documents").size()).isEqualTo(2);
        assertThat(map.path("edges").size()).isGreaterThan(0);
        JsonNode n = map.path("nodes").get(0);
        assertThat(n.path("color").asString()).matches("#[0-9a-f]{6}");
        assertThat(Math.abs(n.path("x").asDouble())).isLessThanOrEqualTo(1.0);
        for (JsonNode e : map.path("edges")) {
            assertThat(e.path("similarity").asDouble()).isBetween(-1.0, 1.0001);
        }
    }

    @Test
    @Order(6)
    void valutazioneDelRecupero() throws Exception {
        HttpResponse<String> r = admin.postJson("/api/admin/eval?k=6", "");
        assertThat(r.statusCode()).isEqualTo(200);
        JsonNode rep = JSON.readTree(r.body());
        assertThat(rep.path("total").asInt()).isEqualTo(72);
        // il corpus del test contiene solo due documenti: molte domande vengono saltate, non contate come errori
        assertThat(rep.path("evaluated").asInt()).isGreaterThan(0);
        assertThat(rep.path("evaluated").asInt() + rep.path("skipped").asInt()).isEqualTo(rep.path("total").asInt());
        assertThat(rep.path("hitAtK").asDouble()).isGreaterThanOrEqualTo(0.5);
        assertThat(user.postJson("/api/admin/eval", "").statusCode()).isEqualTo(403);
    }

    @Test
    @Order(7)
    void mappaPerSignificato() throws Exception {
        String body = """
                {"axes":[{"negative":"layout CSS flexbox griglia colonne","positive":"React componenti hook stato props"},
                         {"negative":"layout CSS flexbox griglia colonne","positive":"React componenti hook stato props"}]}""";
        HttpResponse<String> r = admin.postJson("/api/map/semantic", body);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        JsonNode m = JSON.readTree(r.body());
        assertThat(m.path("axes").size()).isEqualTo(2);
        assertThat(m.path("axes").get(0).path("explainedVariance").asDouble()).isBetween(0.0, 1.0);
        // due assi identici: il coseno e' 1 e deve comparire un avviso di correlazione
        assertThat(m.path("axisCosines").get(0).asDouble()).isGreaterThan(0.99);
        assertThat(m.path("warnings").toString()).contains("correlati");

        String reactId = null;
        for (JsonNode d : m.path("documents")) {
            if (d.path("filename").asString().contains("React")) reactId = d.path("id").asString();
        }
        assertThat(reactId).isNotNull();
        double reactX = 0, otherX = 0;
        int reactN = 0, otherN = 0;
        for (JsonNode n : m.path("nodes")) {
            assertThat(Math.abs(n.path("x").asDouble())).isLessThanOrEqualTo(1.0);
            assertThat(n.path("z").asDouble()).isZero(); // asse non definito
            if (reactId.equals(n.path("documentId").asString())) { reactX += n.path("x").asDouble(); reactN++; }
            else { otherX += n.path("x").asDouble(); otherN++; }
        }
        // i chunk del documento React stanno verso il polo "React", quelli di CSS verso l'altro
        assertThat(reactX / reactN).isGreaterThan(otherX / otherN);

        assertThat(admin.postJson("/api/map/semantic", "{\"axes\":[]}").statusCode()).isEqualTo(400);
        assertThat(admin.postJson("/api/map/semantic", "{\"axes\":[{\"negative\":\"a\",\"positive\":\"A\"}]}").statusCode()).isEqualTo(400);
        // l'altro utente non ha chunk: mappa vuota, nessun dato altrui
        assertThat(JSON.readTree(user.postJson("/api/map/semantic", body).body()).path("nodes").size()).isZero();
    }

    @Test
    @Order(8)
    void interruttoreQdrantEFallback() throws Exception {
        JsonNode st = JSON.readTree(admin.get("/api/admin/vector/status").body());
        assertThat(st.path("effective").asString()).isEqualTo("pgvector");
        assertThat(st.path("qdrantAvailable").asBoolean()).isFalse();
        // Qdrant non e' avviato: lo switch viene rifiutato e pgvector continua a rispondere
        var put = admin.http.send(HttpRequest.newBuilder(URI.create(admin.base + "/api/admin/vector"))
                .header("Content-Type", "application/json").header("X-XSRF-TOKEN", admin.xsrf())
                .PUT(HttpRequest.BodyPublishers.ofString("{\"active\":\"qdrant\"}")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(put.statusCode()).isEqualTo(409);
        assertThat(admin.chat(null, "Che cos'e' useState?")).isNotEmpty();
    }

    @Test
    @Order(9)
    void cancellazioneRimuoveChunkEMappa() throws Exception {
        assertThat(admin.send("DELETE", "/api/documents/" + cssDocId).statusCode()).isEqualTo(204);
        JsonNode map = JSON.readTree(admin.get("/api/map?k=3").body());
        assertThat(map.path("documents").size()).isEqualTo(1);
    }

    @Test
    @Order(10)
    void benchmarkSinteticoSoloPgvector() throws Exception {
        assertThat(user.postJson("/api/admin/benchmark", "{}").statusCode()).isEqualTo(403);
        var start = admin.postJson("/api/admin/benchmark",
                "{\"dataset\":\"synthetic\",\"size\":1000,\"queries\":20,\"k\":5,\"concurrency\":2,\"efSweep\":[20,80]}");
        assertThat(start.statusCode()).as(start.body()).isEqualTo(202);
        JsonNode job = null;
        for (int i = 0; i < 240; i++) {
            job = JSON.readTree(admin.get("/api/admin/benchmark").body());
            if (!job.path("status").asString().equals("RUNNING")) {
                break;
            }
            Thread.sleep(500);
        }
        assertThat(job.path("status").asString()).as(job.toString()).isEqualTo("DONE");
        JsonNode result = job.path("result");
        JsonNode pg = result.path("engines").get(0);
        assertThat(pg.path("available").asBoolean()).isTrue();
        assertThat(pg.path("sweep").size()).isEqualTo(2);
        // con 1000 vettori e ef=80 l'HNSW deve ritrovare quasi tutti i vicini esatti
        assertThat(pg.path("sweep").get(1).path("recallAtK").asDouble()).isGreaterThan(0.9);
        assertThat(pg.path("concurrent").path("qps").asDouble()).isGreaterThan(0);
        assertThat(result.path("engines").get(1).path("available").asBoolean()).isFalse();
        System.out.println("BENCH pgvector: " + pg);
    }
}
