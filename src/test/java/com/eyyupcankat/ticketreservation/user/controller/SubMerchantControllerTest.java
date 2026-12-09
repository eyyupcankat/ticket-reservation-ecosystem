package com.eyyupcankat.ticketreservation.user.controller;

import com.eyyupcankat.ticketreservation.common.config.JacksonConfig;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantOnboardingRequestDto;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantResponseDto;
import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
import com.eyyupcankat.ticketreservation.payment.service.SubMerchantService;
import com.eyyupcankat.ticketreservation.user.service.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code POST /api/v1/users/sub-merchant} uç noktası için Spring Security RBAC
 * ({@code @PreAuthorize("hasRole('ORGANIZER')")}), kimlik doğrulama (401/403) ve
 * {@code @ValidSubMerchantOnboarding} Jakarta Bean Validation kurallarını test eden
 * {@link WebMvcTest} dilim (slice) test sınıfıdır.
 */
@WebMvcTest(
        controllers = UserController.class,
        useDefaultFilters = false,
        includeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {UserController.class, GlobalExceptionHandler.class, GlobalResponseHandler.class}
        )
)
@Import({SubMerchantControllerTest.TestSecurityConfig.class, JacksonConfig.class})
@DisplayName("UserController /sub-merchant @WebMvcTest Güvenlik ve Doğrulama Testleri")
class SubMerchantControllerTest {

    private static final String SUB_MERCHANT_URL = "/api/v1/users/sub-merchant";
    private static final String VALID_TCKN = "10000000146";
    private static final String VALID_VKN = "1234567890";
    private static final String VALID_IBAN = "TR330006100519786457841326";
    private static final String INVALID_MOD97_IBAN = "TR340006100519786457841326";
    private static final String INVALID_CHECKSUM_TCKN = "10000000147";

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private SubMerchantService subMerchantService;

    /**
     * Dilim testinde yalnızca gerçek {@code @PreAuthorize} metod güvenliği ve
     * kimliksiz erişim (401 Unauthorized) davranışını etkinleştiren yalıtılmış güvenlik yapılandırması.
     */
    @TestConfiguration
    @EnableWebSecurity
    @EnableMethodSecurity
    static class TestSecurityConfig {

        @Bean
        SecurityFilterChain testSecurityFilterChain(HttpSecurity http) throws Exception {
            return http
                    .csrf(AbstractHttpConfigurer::disable)
                    .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .exceptionHandling(ex -> ex
                            .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                    .build();
        }
    }

    @Test
    @WithMockUser(username = "organizer@test.com", roles = "ORGANIZER")
    @DisplayName("ORGANIZER rolü ve matematiksel olarak geçerli TCKN/TR IBAN ile 200 OK döner")
    void onboardSubMerchant_AsOrganizerWithValidPayload_ShouldReturn200() throws Exception {
        // Given
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.PERSONAL,
                VALID_IBAN,
                VALID_TCKN,
                null,
                "Ahmet Yilmaz",
                "Besiktas Istanbul",
                null,
                "organizer@test.com",
                "+905551112233");

        SubMerchantResponseDto responseDto = new SubMerchantResponseDto(
                "iyz-sub-key-101",
                SubMerchantType.PERSONAL,
                "*******0146",
                "TR** **** **** **** **** **** 26",
                true);

        given(subMerchantService.onboardSubMerchant(
                eq("organizer@test.com"), any(SubMerchantOnboardingRequestDto.class)))
                .willReturn(responseDto);

        // When & Then
        mockMvc.perform(post(SUB_MERCHANT_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.subMerchantKey", is("iyz-sub-key-101")))
                .andExpect(jsonPath("$.payload.subMerchantType", is("PERSONAL")))
                .andExpect(jsonPath("$.payload.identityMasked", is("*******0146")))
                .andExpect(jsonPath("$.payload.ibanMasked", is("TR** **** **** **** **** **** 26")))
                .andExpect(jsonPath("$.payload.isVerified", is(true)));
    }

    @Test
    @WithMockUser(username = "buyer@test.com", roles = "USER")
    @DisplayName("USER rolündeki kullanıcı için @PreAuthorize engeli 403 Forbidden döner")
    void onboardSubMerchant_AsUserRole_ShouldReturn403() throws Exception {
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.PERSONAL,
                VALID_IBAN,
                VALID_TCKN,
                null,
                "Ahmet Yilmaz",
                "Besiktas Istanbul",
                null,
                "buyer@test.com",
                "+905551112233");

        mockMvc.perform(post(SUB_MERCHANT_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status", is(403)));

        verifyNoInteractions(subMerchantService);
    }

    @Test
    @DisplayName("Kimlik doğrulaması olmayan (anonymous) istek 401 Unauthorized döner")
    void onboardSubMerchant_AsAnonymous_ShouldReturn401() throws Exception {
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.PERSONAL,
                VALID_IBAN,
                VALID_TCKN,
                null,
                "Ahmet Yilmaz",
                "Besiktas Istanbul",
                null,
                "anon@test.com",
                "+905551112233");

        mockMvc.perform(post(SUB_MERCHANT_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(subMerchantService);
    }

    @Test
    @WithMockUser(username = "organizer@test.com", roles = "ORGANIZER")
    @DisplayName("Geçersiz Mod-97 sağlama toplamına sahip TR IBAN ile 400 Bad Request döner")
    void onboardSubMerchant_WithInvalidIbanMod97_ShouldReturn400() throws Exception {
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.PERSONAL,
                INVALID_MOD97_IBAN,
                VALID_TCKN,
                null,
                "Ahmet Yilmaz",
                "Besiktas Istanbul",
                null,
                "organizer@test.com",
                "+905551112233");

        mockMvc.perform(post(SUB_MERCHANT_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message.iban").exists());

        verifyNoInteractions(subMerchantService);
    }

    @Test
    @WithMockUser(username = "organizer@test.com", roles = "ORGANIZER")
    @DisplayName("11. hane sağlama toplamı hatalı TCKN ile 400 Bad Request döner")
    void onboardSubMerchant_WithInvalidTcknChecksum_ShouldReturn400() throws Exception {
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.PERSONAL,
                VALID_IBAN,
                INVALID_CHECKSUM_TCKN,
                null,
                "Ahmet Yilmaz",
                "Besiktas Istanbul",
                null,
                "organizer@test.com",
                "+905551112233");

        mockMvc.perform(post(SUB_MERCHANT_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message.tckn").exists());

        verifyNoInteractions(subMerchantService);
    }

    @Test
    @WithMockUser(username = "organizer@test.com", roles = "ORGANIZER")
    @DisplayName("Çapraz alan uyumsuzluğu (LIMITED_OR_JOINT_STOCK_COMPANY ile VKN yerine TCKN gönderimi) 400 Bad Request döner")
    void onboardSubMerchant_WithCrossFieldMismatch_ShouldReturn400() throws Exception {
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.LIMITED_OR_JOINT_STOCK_COMPANY,
                VALID_IBAN,
                VALID_TCKN,
                null,
                "Mehmet Demir",
                "Levent Istanbul",
                "Bilet A.S.",
                "organizer@test.com",
                "+905551112233");

        mockMvc.perform(post(SUB_MERCHANT_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message.vkn").exists())
                .andExpect(jsonPath("$.message.tckn").exists());

        verifyNoInteractions(subMerchantService);
    }

    @Test
    @WithMockUser(username = "organizer@test.com", roles = "ORGANIZER")
    @DisplayName("PERSONAL tipinde TCKN yanında VKN de gönderilirse çapraz alan ihlali 400 Bad Request döner")
    void onboardSubMerchant_PersonalWithVknPresent_ShouldReturn400() throws Exception {
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.PERSONAL,
                VALID_IBAN,
                VALID_TCKN,
                VALID_VKN,
                "Ahmet Yilmaz",
                "Besiktas Istanbul",
                null,
                "organizer@test.com",
                "+905551112233");

        mockMvc.perform(post(SUB_MERCHANT_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message.vkn").exists());

        verifyNoInteractions(subMerchantService);
    }
}
