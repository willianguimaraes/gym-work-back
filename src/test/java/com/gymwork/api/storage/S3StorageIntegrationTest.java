package com.gymwork.api.storage;

import static com.gymwork.api.support.ApiClient.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.gymwork.api.support.ApiClient;
import com.gymwork.api.support.IntegrationTest;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** Fotos num bucket S3 (S3 local no lugar do Cloudflare R2): upload, URL assinada e exclusão. */
class S3StorageIntegrationTest extends IntegrationTest {

    private static final String BUCKET = "gym-work-photos";

    private static final String ACCESS_KEY = "test-access";
    private static final String SECRET_KEY = "test-secret";

    /** S3 local (Adobe S3Mock); a imagem oficial do MinIO saiu do Docker Hub. */
    @Container
    static final GenericContainer<?> S3 = new GenericContainer<>("adobe/s3mock:4.7.0")
            .withExposedPorts(9090)
            .withEnv("COM_ADOBE_TESTING_S3MOCK_STORE_INITIAL_BUCKETS", BUCKET)
            .waitingFor(Wait.forHttp("/").forPort(9090).forStatusCodeMatching(code -> code < 500));

    private static String endpoint() {
        return "http://" + S3.getHost() + ":" + S3.getMappedPort(9090);
    }

    @DynamicPropertySource
    static void bucket(DynamicPropertyRegistry registry) {
        registry.add("app.storage.s3.bucket", () -> BUCKET);
        registry.add("app.storage.s3.endpoint", S3StorageIntegrationTest::endpoint);
        registry.add("app.storage.s3.region", () -> "auto");
        registry.add("app.storage.s3.access-key", () -> ACCESS_KEY);
        registry.add("app.storage.s3.secret-key", () -> SECRET_KEY);
    }

    private static S3Client client() {
        return S3Client.builder()
                .endpointOverride(URI.create(endpoint()))
                .region(Region.of("auto"))
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(ACCESS_KEY, SECRET_KEY)))
                .build();
    }

    @Autowired
    private StorageService storageService;

    @Test
    void usesTheBucketWhenConfigured() {
        assertThat(storageService).isInstanceOf(S3StorageService.class);
    }

    @Test
    void photoGoesToTheBucketAndIsServedBySignedUrl() throws Exception {
        Session session = register(uniqueEmail());
        ApiClient api = new ApiClient(mvc, session);
        String id = read(api.post("/api/assessments", "{\"assessedOn\":\"%s\"}".formatted(LocalDate.now()))
                .andExpect(status().isCreated()), "$.id");

        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), "png", png);
        String url = read(mvc.perform(multipart("/api/assessments/{id}/photos", id)
                        .file(new MockMultipartFile("file", "frente.png", "image/png", png.toByteArray()))
                        .param("position", "FRONT")
                        .header("Authorization", session.bearer()))
                .andExpect(status().isCreated()), "$.url");

        try (S3Client client = client()) {
            assertThat(client.listObjectsV2(b -> b.bucket(BUCKET)).contents()).isNotEmpty();
        }
        mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(png.toByteArray()));

        // excluir a avaliação apaga o arquivo do bucket depois do commit
        api.delete("/api/assessments/{id}", id).andExpect(status().isNoContent());
        mvc.perform(get(url)).andExpect(status().isNotFound());
    }

    @Test
    void storesReadsAndDeletesObjects() throws Exception {
        storageService.put("test/arquivo.jpg", new byte[] {1, 2, 3});
        var resource = storageService.get("test/arquivo.jpg").orElseThrow();
        assertThat(resource.contentLength()).isEqualTo(3);
        try (var in = resource.getInputStream()) {
            assertThat(in.readAllBytes()).containsExactly(1, 2, 3);
        }
        try (S3Client client = client()) {
            assertThat(client.headObject(b -> b.bucket(BUCKET).key("test/arquivo.jpg")).contentType())
                    .isEqualTo("image/jpeg");
        }

        storageService.delete("test/arquivo.jpg");
        storageService.delete("test/arquivo.jpg"); // não falha se já não existe
        assertThat(storageService.get("test/arquivo.jpg")).isEmpty();
        try (S3Client client = client()) {
            assertThatThrownBy(() -> client.headObject(b -> b.bucket(BUCKET).key("test/arquivo.jpg")))
                    .isInstanceOf(software.amazon.awssdk.services.s3.model.S3Exception.class);
        }
        assertThatThrownBy(() -> storageService.get("../fora.jpg")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bucketWithoutCredentialsFailsAtStartup() {
        StorageProperties properties = new StorageProperties("/tmp/x", "s".repeat(32), Duration.ofMinutes(5),
                new StorageProperties.S3(BUCKET, "https://.r2.cloudflarestorage.com", "auto", "", ""));
        assertThatThrownBy(() -> new StorageConfig().storageService(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("R2_ACCESS_KEY_ID");
    }

}
