package com.eyyupcankat.ticketreservation.payment.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link IyzicoProperties} yapılandırma sınıfının varsayılan değerlerini ve
 * fail-fast (hızlı hata verme) doğrulama kurallarını test eden birim test sınıfıdır.
 *
 * <p><b>Test Kapsamı:</b>
 * <ul>
 *   <li>Varsayılan çalışma modunun {@link IyzicoMode#MOCK} olması ve anahtarlar olmadan
 *       {@link IyzicoProperties#validate()} metodunun hatasız geçmesi.</li>
 *   <li>{@link IyzicoMode#LIVE} modunda {@code baseUrl}, {@code apiKey} veya {@code secretKey}
 *       eksik/boş olduğunda {@link IllegalStateException} fırlatılması (fail-secure).</li>
 *   <li>{@link IyzicoMode#LIVE} modunda tüm zorunlu alanlar doluysa doğrulamanın başarıyla geçmesi.</li>
 * </ul>
 */
@DisplayName("IyzicoProperties - Yapılandırma ve Fail-Fast Doğrulama Testleri")
class IyzicoPropertiesTest {

    @Test
    @DisplayName("Varsayılan mod MOCK olmalı ve anahtarlar olmadan validate() başarıyla geçmelidir")
    void shouldDefaultToMockModeAndPassValidationWithoutKeys() {
        // Given
        IyzicoProperties properties = new IyzicoProperties();

        // Then
        assertThat(properties.getMode()).isEqualTo(IyzicoMode.MOCK);
        assertThat(properties.getConnectTimeoutMs()).isEqualTo(3000);
        assertThat(properties.getReadTimeoutMs()).isEqualTo(5000);
        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("LIVE modunda baseUrl eksik veya boş olduğunda IllegalStateException fırlatmalıdır")
    void shouldFailFastWhenLiveModeMissingBaseUrl() {
        // Given
        IyzicoProperties properties = createValidLiveProperties();
        properties.setBaseUrl("   ");

        // When & Then
        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("base-url");
    }

    @Test
    @DisplayName("LIVE modunda apiKey eksik veya null olduğunda IllegalStateException fırlatmalıdır")
    void shouldFailFastWhenLiveModeMissingApiKey() {
        // Given
        IyzicoProperties properties = createValidLiveProperties();
        properties.setApiKey(null);

        // When & Then
        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("api-key");
    }

    @Test
    @DisplayName("LIVE modunda secretKey eksik veya boş olduğunda IllegalStateException fırlatmalıdır")
    void shouldFailFastWhenLiveModeMissingSecretKey() {
        // Given
        IyzicoProperties properties = createValidLiveProperties();
        properties.setSecretKey("");

        // When & Then
        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("secret-key");
    }

    @Test
    @DisplayName("LIVE modunda tüm zorunlu alanlar doldurulduğunda validate() başarıyla geçmelidir")
    void shouldPassValidationWhenLiveModeHasAllRequiredFields() {
        // Given
        IyzicoProperties properties = createValidLiveProperties();

        // When & Then
        assertThatCode(properties::validate).doesNotThrowAnyException();
    }

    private IyzicoProperties createValidLiveProperties() {
        IyzicoProperties properties = new IyzicoProperties();
        properties.setMode(IyzicoMode.LIVE);
        properties.setBaseUrl("https://sandbox-api.iyzipay.com");
        properties.setApiKey("sandbox-api-key-test");
        properties.setSecretKey("sandbox-secret-key-test");
        return properties;
    }
}
