package com.eyyupcankat.ticketreservation.common.security;

import com.eyyupcankat.ticketreservation.common.config.JacksonConfig;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.common.security.config.CorsProperties;
import com.eyyupcankat.ticketreservation.common.security.config.SecurityConfig;
import com.eyyupcankat.ticketreservation.common.security.handler.AuthEntryPointJwt;
import com.eyyupcankat.ticketreservation.common.security.handler.CustomAccessDeniedHandler;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtAuthenticationFilter;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtTokenProvider;
import com.eyyupcankat.ticketreservation.common.security.service.CustomUserDetailsService;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.controller.EventController;
import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventUpdateRequestDto;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.service.EventService;
import com.eyyupcankat.ticketreservation.payment.service.SubMerchantService;
import com.eyyupcankat.ticketreservation.report.controller.EventReportController;
import com.eyyupcankat.ticketreservation.report.dto.EventReportCreateRequestDto;
import com.eyyupcankat.ticketreservation.report.dto.EventReportResponseDto;
import com.eyyupcankat.ticketreservation.report.enums.ReportReason;
import com.eyyupcankat.ticketreservation.report.enums.ReportStatus;
import com.eyyupcankat.ticketreservation.report.service.EventReportService;
import com.eyyupcankat.ticketreservation.seat.controller.SeatController;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateRequestDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.service.SeatGenerationService;
import com.eyyupcankat.ticketreservation.seat.service.SeatService;
import com.eyyupcankat.ticketreservation.ticket.controller.TicketController;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.service.TicketService;
import com.eyyupcankat.ticketreservation.user.controller.UserController;
import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.UserRoleUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.service.UserService;
import com.eyyupcankat.ticketreservation.venue.controller.VenueController;
import com.eyyupcankat.ticketreservation.venue.controller.VenueSeatMapController;
import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueUpdateRequestDto;
import com.eyyupcankat.ticketreservation.venue.service.VenueSeatMapService;
import com.eyyupcankat.ticketreservation.venue.service.VenueService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Rol ve Sahiplik Bazlı Erişim Denetimi (RBAC & Data Ownership) Kapsamlı Dilim
 * Testleri (Slice Tests).
 *
 * <p>
 * Spring Boot 4 ve Spring Security 7 standartları:
 * <ul>
 * <li>{@link WebMvcTest}
 * (org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest)</li>
 * <li>Spring 7 {@link MockitoBean}
 * (org.springframework.test.context.bean.override.mockito.MockitoBean)</li>
 * <li>SpEL veri sahipliği denetimleri: {@code @securityService.isAccountOwner},
 * {@code isVenueOwner}, {@code isEventOrganizer}, {@code isTicketOwner}</li>
 * </ul>
 */
@WebMvcTest(controllers = {
                UserController.class,
                VenueController.class,
                VenueSeatMapController.class,
                EventController.class,
                SeatController.class,
                TicketController.class,
                EventReportController.class
})
@Import({
                SecurityConfig.class,
                CorsProperties.class,
                AuthEntryPointJwt.class,
                CustomAccessDeniedHandler.class,
                JwtAuthenticationFilter.class,
                GlobalExceptionHandler.class,
                GlobalResponseHandler.class,
                JacksonConfig.class
})
@DisplayName("Security RBAC & Ownership Slice Tests")
class SecurityRbacTest {

        @Autowired
        private WebApplicationContext context;

        private MockMvc mockMvc;

        @Autowired
        private ObjectMapper objectMapper;

        @BeforeEach
        void setUp() {
                mockMvc = MockMvcBuilders
                                .webAppContextSetup(context)
                                .apply(springSecurity())
                                .build();
        }

        // Security Filter & SpEL Dependencies
        @MockitoBean
        private JwtTokenProvider jwtTokenProvider;

        @MockitoBean
        private CustomUserDetailsService userDetailsService;

        @MockitoBean(name = "securityService")
        private SecurityService securityService;

        // Domain Service Mocks
        @MockitoBean
        private UserService userService;

        @MockitoBean
        private SubMerchantService subMerchantService;

        @MockitoBean
        private VenueService venueService;

        @MockitoBean
        private VenueSeatMapService venueSeatMapService;

        @MockitoBean
        private EventService eventService;

        @MockitoBean
        private SeatService seatService;

        @MockitoBean
        private SeatGenerationService seatGenerationService;

        @MockitoBean
        private TicketService ticketService;

        @MockitoBean
        private EventReportService eventReportService;

        // ─── 1. Public Endpoints (Kimlik Doğrulamasız 200 OK)
        // ─────────────────────────

        @Test
        @DisplayName("Public: GET /api/v1/events kimlik doğrulaması olmadan 200 döner")
        void public_GetEvents_ShouldReturn200() throws Exception {
                given(eventService.searchEvents(any(), any()))
                                .willReturn(new PageImpl<>(List.of()));

                mockMvc.perform(get("/api/v1/events"))
                                .andExpect(status().isOk());
        }

        @Test
        @DisplayName("Public: GET /api/v1/venues kimlik doğrulaması olmadan 200 döner")
        void public_GetVenues_ShouldReturn200() throws Exception {
                given(venueService.getVenues(any(), any(), any()))
                                .willReturn(new PageImpl<>(List.of()));

                mockMvc.perform(get("/api/v1/venues"))
                                .andExpect(status().isOk());
        }

        @Test
        @DisplayName("Public: GET /api/v1/seats kimlik doğrulaması olmadan 200 döner")
        void public_GetSeats_ShouldReturn200() throws Exception {
                given(seatService.getSeats(any(), any(), any()))
                                .willReturn(new PageImpl<>(List.of()));

                mockMvc.perform(get("/api/v1/seats"))
                                .andExpect(status().isOk());
        }

        // ─── 2. 401 Unauthorized (Kimliği Doğrulanmamış İstekler) ───────────────────

        @Test
        @DisplayName("401 Unauthorized: Giriş yapmadan POST /api/v1/users çağrılırsa 401 döner")
        void unauthenticated_CreateUser_ShouldReturn401() throws Exception {
                UserCreateRequestDto dto = UserCreateRequestDto.builder()
                                .email("test@example.com")
                                .password("pass123")
                                .build();

                mockMvc.perform(post("/api/v1/users")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @DisplayName("401 Unauthorized: Giriş yapmadan POST /api/v1/venues çağrılırsa 401 döner")
        void unauthenticated_CreateVenue_ShouldReturn401() throws Exception {
                VenueCreateRequestDto dto = VenueCreateRequestDto.builder()
                                .name("Zorlu")
                                .city("Istanbul")
                                .address("Besiktas")
                                .build();

                mockMvc.perform(post("/api/v1/venues")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @DisplayName("401 Unauthorized: Giriş yapmadan POST /api/v1/tickets çağrılırsa 401 döner")
        void unauthenticated_PurchaseTicket_ShouldReturn401() throws Exception {
                TicketPurchaseRequestDto dto = TicketPurchaseRequestDto.builder()
                                .userId(UUID.randomUUID())
                                .seatId(UUID.randomUUID())
                                .eventId(UUID.randomUUID())
                                .cardToken("tok_test_card_123")
                                .build();

                mockMvc.perform(post("/api/v1/tickets")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @DisplayName("401 Unauthorized: Giriş yapmadan PATCH /api/v1/users/{id}/verify çağrılırsa 401 döner")
        void unauthenticated_VerifyUser_ShouldReturn401() throws Exception {
                mockMvc.perform(patch("/api/v1/users/{id}/verify", UUID.randomUUID()))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @DisplayName("401 Unauthorized: Giriş yapmadan PATCH /api/v1/events/{id}/verify çağrılırsa 401 döner")
        void unauthenticated_VerifyEvent_ShouldReturn401() throws Exception {
                mockMvc.perform(patch("/api/v1/events/{id}/verify", UUID.randomUUID()))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        // ─── 3. 403 Forbidden: Yetersiz Rol (Role-Based RBAC) ───────────────────────

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER rolü POST /api/v1/users (Admin ucu) çağırdığında 403 döner")
        void userRole_CreateUser_ShouldReturn403() throws Exception {
                UserCreateRequestDto dto = UserCreateRequestDto.builder()
                                .email("new@example.com")
                                .password("pass123")
                                .build();

                mockMvc.perform(post("/api/v1/users")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER rolü PATCH /api/v1/users/{id}/verify (Admin ucu) çağırdığında 403 döner")
        void userRole_VerifyUser_ShouldReturn403() throws Exception {
                mockMvc.perform(patch("/api/v1/users/{id}/verify", UUID.randomUUID()))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: ORGANIZER rolü PATCH /api/v1/users/{id}/verify (Admin ucu) çağırdığında 403 döner")
        void organizerRole_VerifyUser_ShouldReturn403() throws Exception {
                mockMvc.perform(patch("/api/v1/users/{id}/verify", UUID.randomUUID()))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER rolü PATCH /api/v1/events/{id}/verify (Admin ucu) çağırdığında 403 döner")
        void userRole_VerifyEvent_ShouldReturn403() throws Exception {
                mockMvc.perform(patch("/api/v1/events/{id}/verify", UUID.randomUUID()))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: ORGANIZER rolü PATCH /api/v1/events/{id}/verify (Admin ucu) çağırdığında 403 döner")
        void organizerRole_VerifyEvent_ShouldReturn403() throws Exception {
                mockMvc.perform(patch("/api/v1/events/{id}/verify", UUID.randomUUID()))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER rolü POST /api/v1/venues (Organizer/Admin ucu) çağırdığında 403 döner")
        void userRole_CreateVenue_ShouldReturn403() throws Exception {
                VenueCreateRequestDto dto = VenueCreateRequestDto.builder()
                                .name("Zorlu")
                                .city("Istanbul")
                                .address("Besiktas")
                                .build();

                mockMvc.perform(post("/api/v1/venues")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER rolü POST /api/v1/events (Organizer/Admin ucu) çağırdığında 403 döner")
        void userRole_CreateEvent_ShouldReturn403() throws Exception {
                LocalDateTime start = LocalDateTime.now().plusDays(5);
                EventCreateRequestDto dto = EventCreateRequestDto.builder()
                                .userId(UUID.randomUUID())
                                .venueId(UUID.randomUUID())
                                .name("Rock")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .build();

                mockMvc.perform(post("/api/v1/events")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: ORGANIZER rolü POST /api/v1/users (Admin ucu) çağırdığında 403 döner")
        void organizerRole_CreateUser_ShouldReturn403() throws Exception {
                UserCreateRequestDto dto = UserCreateRequestDto.builder()
                                .email("new@example.com")
                                .password("pass123")
                                .build();

                mockMvc.perform(post("/api/v1/users")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        // ─── 4. 403 Forbidden: Veri Sahipliği İhlali (Ownership / SpEL) ─────────────

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER başkasının profilini (GET /users/{id}) sorguladığında 403 döner")
        void userRole_GetUserById_WhenNotAccountOwner_ShouldReturn403() throws Exception {
                UUID otherId = UUID.randomUUID();
                given(securityService.isAccountOwner(otherId)).willReturn(false);

                mockMvc.perform(get("/api/v1/users/{id}", otherId))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: ORGANIZER başkasının mekanını (DELETE /venues/{id}) silmeye çalıştığında 403 döner")
        void organizerRole_DeleteVenue_WhenNotVenueOwner_ShouldReturn403() throws Exception {
                UUID venueId = UUID.randomUUID();
                given(securityService.isVenueOwner(venueId)).willReturn(false);

                mockMvc.perform(delete("/api/v1/venues/{id}", venueId))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: ORGANIZER başkasının salon krokisini (PUT /venues/{id}/seat-map) güncellerse 403 döner")
        void organizerRole_UpdateSeatMap_WhenNotVenueOwner_ShouldReturn403() throws Exception {
                UUID venueId = UUID.randomUUID();
                given(securityService.isVenueOwner(venueId)).willReturn(false);

                VenueSeatMapRequestDto requestDto = VenueSeatMapRequestDto.builder()
                                .layoutJson("{\"rows\": 10}")
                                .build();

                mockMvc.perform(put("/api/v1/venues/{id}/seat-map", venueId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(requestDto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: ORGANIZER başkasının etkinliğinin statüsünü güncellerse 403 döner")
        void organizerRole_UpdateEventStatus_WhenNotEventOrganizer_ShouldReturn403() throws Exception {
                UUID eventId = UUID.randomUUID();
                given(securityService.isEventOrganizer(eventId)).willReturn(false);

                mockMvc.perform(patch("/api/v1/events/{id}/status", eventId)
                                .param("status", "PUBLISHED"))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: ORGANIZER başkasının etkinliğine toplu koltuk üretmeye çalışırsa 403 döner")
        void organizerRole_BulkSeats_WhenNotEventOrganizer_ShouldReturn403() throws Exception {
                UUID eventId = UUID.randomUUID();
                given(securityService.isEventOrganizer(eventId)).willReturn(false);

                SeatBulkCreateRequestDto dto = SeatBulkCreateRequestDto.builder()
                                .eventId(eventId)
                                .totalSeats(100)
                                .basePrice(BigDecimal.valueOf(100))
                                .seatCodePrefix("A")
                                .build();

                mockMvc.perform(post("/api/v1/seats/bulk")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER başkasının bilet detayını (GET /tickets/{id}) sorgularsa 403 döner")
        void userRole_GetTicketById_WhenNotTicketOwner_ShouldReturn403() throws Exception {
                UUID ticketId = UUID.randomUUID();
                given(securityService.isTicketOwner(ticketId)).willReturn(false);

                mockMvc.perform(get("/api/v1/tickets/{id}", ticketId))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER başkasının biletini iade etmeye (POST /tickets/{id}/refund) çalışırsa 403 döner")
        void userRole_RefundTicket_WhenNotTicketOwner_ShouldReturn403() throws Exception {
                UUID ticketId = UUID.randomUUID();
                given(securityService.isTicketOwner(ticketId)).willReturn(false);

                mockMvc.perform(post("/api/v1/tickets/{id}/refund", ticketId))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        // ─── 5. Yetkili Başarı Senaryoları (200 / 201) ──────────────────────────────

        @Test
        @WithMockUser(username = "admin@example.com", roles = { "ADMIN" })
        @DisplayName("201 Created: ADMIN POST /api/v1/users ile kullanıcı oluşturabilir")
        void adminRole_CreateUser_ShouldReturn201() throws Exception {
                UserCreateRequestDto dto = UserCreateRequestDto.builder()
                                .email("admincreated@example.com")
                                .password("pass123")
                                .build();

                UserResponseDto responseDto = UserResponseDto.builder()
                                .id(UUID.randomUUID())
                                .email(dto.getEmail())
                                .role(Role.USER)
                                .build();

                given(userService.createUser(any())).willReturn(responseDto);

                mockMvc.perform(post("/api/v1/users")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.payload.email", is("admincreated@example.com")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("200 OK: USER kendi profilini (@securityService.isAccountOwner) sorgulayabilir")
        void userRole_GetUserById_WhenAccountOwner_ShouldReturn200() throws Exception {
                UUID myId = UUID.randomUUID();
                given(securityService.isAccountOwner(myId)).willReturn(true);

                UserResponseDto responseDto = UserResponseDto.builder()
                                .id(myId)
                                .email("user@example.com")
                                .role(Role.USER)
                                .build();
                given(userService.getUserById(myId)).willReturn(responseDto);

                mockMvc.perform(get("/api/v1/users/{id}", myId))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.id", is(myId.toString())));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("201 Created: ORGANIZER POST /api/v1/events ile etkinlik oluşturabilir")
        void organizerRole_CreateEvent_ShouldReturn201() throws Exception {
                LocalDateTime start = LocalDateTime.now().plusDays(10);
                EventCreateRequestDto dto = EventCreateRequestDto.builder()
                                .userId(UUID.randomUUID())
                                .venueId(UUID.randomUUID())
                                .name("Jazz Festival")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .build();

                EventResponseDto responseDto = EventResponseDto.builder()
                                .id(UUID.randomUUID())
                                .name("Jazz Festival")
                                .status(EventStatus.DRAFT)
                                .build();

                given(eventService.createEvent(any())).willReturn(responseDto);

                mockMvc.perform(post("/api/v1/events")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.payload.name", is("Jazz Festival")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("201 Created: USER POST /api/v1/tickets ile bilet satın alabilir")
        void userRole_PurchaseTicket_ShouldReturn201() throws Exception {
                TicketPurchaseRequestDto dto = TicketPurchaseRequestDto.builder()
                                .userId(UUID.randomUUID())
                                .seatId(UUID.randomUUID())
                                .eventId(UUID.randomUUID())
                                .cardToken("tok_test_card_123")
                                .build();

                TicketResponseDto responseDto = TicketResponseDto.builder()
                                .id(UUID.randomUUID())
                                .status(TicketStatus.COMPLETED)
                                .build();

                given(ticketService.purchaseTicket(any())).willReturn(responseDto);

                mockMvc.perform(post("/api/v1/tickets")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.payload.status", is("COMPLETED")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("200 OK: USER kendi biletini (@securityService.isTicketOwner) sorgulayabilir")
        void userRole_GetTicketById_WhenTicketOwner_ShouldReturn200() throws Exception {
                UUID ticketId = UUID.randomUUID();
                given(securityService.isTicketOwner(ticketId)).willReturn(true);

                TicketResponseDto responseDto = TicketResponseDto.builder()
                                .id(ticketId)
                                .status(TicketStatus.COMPLETED)
                                .build();
                given(ticketService.getTicketById(ticketId)).willReturn(responseDto);

                mockMvc.perform(get("/api/v1/tickets/{id}", ticketId))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.id", is(ticketId.toString())));
        }

        @Test
        @WithMockUser(username = "admin@example.com", roles = { "ADMIN" })
        @DisplayName("200 OK: ADMIN PATCH /api/v1/users/{id}/verify ile organizatörü onaylayabilir")
        void adminRole_VerifyUser_ShouldReturn200() throws Exception {
                UUID userId = UUID.randomUUID();
                UserResponseDto responseDto = UserResponseDto.builder()
                                .id(userId)
                                .email("organizer@example.com")
                                .role(Role.ORGANIZER)
                                .isVerified(true)
                                .build();

                given(userService.verifyUser(userId)).willReturn(responseDto);

                mockMvc.perform(patch("/api/v1/users/{id}/verify", userId))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.isVerified", is(true)));
        }

        @Test
        @WithMockUser(username = "admin@example.com", roles = { "ADMIN" })
        @DisplayName("200 OK: ADMIN PATCH /api/v1/events/{id}/verify ile etkinliği onaylayabilir")
        void adminRole_VerifyEvent_ShouldReturn200() throws Exception {
                UUID eventId = UUID.randomUUID();
                EventResponseDto responseDto = EventResponseDto.builder()
                                .id(eventId)
                                .name("Rock Festival")
                                .status(EventStatus.PUBLISHED)
                                .isVerified(true)
                                .build();

                given(eventService.verifyEvent(eventId)).willReturn(responseDto);

                mockMvc.perform(patch("/api/v1/events/{id}/verify", eventId))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.isVerified", is(true)));
        }

        // ═════════════════════════════════════════════════════════════════════════════
        // Aşama 3.7: Kaynak Güncellemeleri ve Sahiplik Güvencesi (Resource Mutations)
        // ═════════════════════════════════════════════════════════════════════════════

        // ─── PUT /api/v1/users/{id} ──────────────────────────────────────────────────

        @Test
        @DisplayName("401 Unauthorized: Anonim kullanıcı PUT /api/v1/users/{id} ile profil güncelleyemez")
        void anonymousUser_UpdateUser_ShouldReturn401() throws Exception {
                UUID userId = UUID.randomUUID();
                UserUpdateRequestDto dto = UserUpdateRequestDto.builder().name("New Name").build();

                mockMvc.perform(put("/api/v1/users/{id}", userId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @WithMockUser(username = "other@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER başkasının profilini güncelleyemez (@securityService.isAccountOwner false)")
        void userRole_UpdateUser_WhenNotAccountOwner_ShouldReturn403() throws Exception {
                UUID targetUserId = UUID.randomUUID();
                given(securityService.isAccountOwner(targetUserId)).willReturn(false);

                UserUpdateRequestDto dto = UserUpdateRequestDto.builder().name("Hacked Name").build();

                mockMvc.perform(put("/api/v1/users/{id}", targetUserId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "owner@example.com", roles = { "USER" })
        @DisplayName("200 OK: USER kendi profilini güncelleyebilir (@securityService.isAccountOwner true)")
        void userRole_UpdateUser_WhenAccountOwner_ShouldReturn200() throws Exception {
                UUID targetUserId = UUID.randomUUID();
                given(securityService.isAccountOwner(targetUserId)).willReturn(true);

                UserUpdateRequestDto dto = UserUpdateRequestDto.builder().name("Updated Name").build();
                UserResponseDto responseDto = UserResponseDto.builder()
                                .id(targetUserId)
                                .name("Updated Name")
                                .email("owner@example.com")
                                .role(Role.USER)
                                .build();
                given(userService.updateUser(eq(targetUserId), any())).willReturn(responseDto);

                mockMvc.perform(put("/api/v1/users/{id}", targetUserId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.name", is("Updated Name")));
        }

        @Test
        @WithMockUser(username = "admin@example.com", roles = { "ADMIN" })
        @DisplayName("200 OK: ADMIN herkesin profilini güncelleyebilir")
        void adminRole_UpdateUser_ShouldReturn200() throws Exception {
                UUID targetUserId = UUID.randomUUID();
                given(securityService.isAccountOwner(targetUserId)).willReturn(true);

                UserUpdateRequestDto dto = UserUpdateRequestDto.builder().name("Admin Override").build();
                UserResponseDto responseDto = UserResponseDto.builder()
                                .id(targetUserId)
                                .name("Admin Override")
                                .email("user@example.com")
                                .role(Role.USER)
                                .build();
                given(userService.updateUser(eq(targetUserId), any())).willReturn(responseDto);

                mockMvc.perform(put("/api/v1/users/{id}", targetUserId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.name", is("Admin Override")));
        }

        // ─── PATCH /api/v1/users/{id}/role ──────────────────────────────────────────

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER rolü PATCH /api/v1/users/{id}/role ile rol değiştiremez")
        void userRole_UpdateUserRole_ShouldReturn403() throws Exception {
                UUID targetUserId = UUID.randomUUID();
                UserRoleUpdateRequestDto dto = UserRoleUpdateRequestDto.builder().role(Role.ADMIN).build();

                mockMvc.perform(patch("/api/v1/users/{id}/role", targetUserId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "admin@example.com", roles = { "ADMIN" })
        @DisplayName("200 OK: ADMIN PATCH /api/v1/users/{id}/role ile kullanıcının rolünü güncelleyebilir")
        void adminRole_UpdateUserRole_ShouldReturn200() throws Exception {
                UUID targetUserId = UUID.randomUUID();
                UserRoleUpdateRequestDto dto = UserRoleUpdateRequestDto.builder().role(Role.ORGANIZER).build();
                UserResponseDto responseDto = UserResponseDto.builder()
                                .id(targetUserId)
                                .email("user@example.com")
                                .role(Role.ORGANIZER)
                                .build();

                given(userService.updateUserRole(eq(targetUserId), any())).willReturn(responseDto);

                mockMvc.perform(patch("/api/v1/users/{id}/role", targetUserId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.role", is("ORGANIZER")));
        }

        // ─── PATCH /api/v1/users/{id}/suspend ───────────────────────────────────────

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER rolü PATCH /api/v1/users/{id}/suspend ile hesap donduramaz")
        void userRole_SuspendUser_ShouldReturn403() throws Exception {
                UUID targetUserId = UUID.randomUUID();

                mockMvc.perform(patch("/api/v1/users/{id}/suspend", targetUserId))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "admin@example.com", roles = { "ADMIN" })
        @DisplayName("200 OK: ADMIN PATCH /api/v1/users/{id}/suspend ile hesabı askıya alabilir")
        void adminRole_SuspendUser_ShouldReturn200() throws Exception {
                UUID targetUserId = UUID.randomUUID();
                UserResponseDto responseDto = UserResponseDto.builder()
                                .id(targetUserId)
                                .email("user@example.com")
                                .isSuspended(true)
                                .build();

                given(userService.suspendUser(eq(targetUserId), eq(true))).willReturn(responseDto);

                mockMvc.perform(patch("/api/v1/users/{id}/suspend", targetUserId)
                                .param("suspended", "true"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.isSuspended", is(true)));
        }

        // ─── PUT /api/v1/events/{id} ─────────────────────────────────────────────────

        @Test
        @DisplayName("401 Unauthorized: Anonim kullanıcı PUT /api/v1/events/{id} ile etkinlik güncelleyemez")
        void anonymousUser_UpdateEvent_ShouldReturn401() throws Exception {
                UUID eventId = UUID.randomUUID();
                LocalDateTime start = LocalDateTime.now().plusDays(5);
                EventUpdateRequestDto dto = EventUpdateRequestDto.builder()
                                .name("Concert")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .venueId(UUID.randomUUID())
                                .build();

                mockMvc.perform(put("/api/v1/events/{id}", eventId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @WithMockUser(username = "organizer2@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: Etkinliğin sahibi olmayan organizatör etkinliği güncelleyemez")
        void organizerRole_UpdateEvent_WhenNotOwner_ShouldReturn403() throws Exception {
                UUID eventId = UUID.randomUUID();
                given(securityService.isEventOrganizer(eventId)).willReturn(false);

                LocalDateTime start = LocalDateTime.now().plusDays(5);
                EventUpdateRequestDto dto = EventUpdateRequestDto.builder()
                                .name("Updated Concert")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .venueId(UUID.randomUUID())
                                .build();

                mockMvc.perform(put("/api/v1/events/{id}", eventId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer1@example.com", roles = { "ORGANIZER" })
        @DisplayName("200 OK: Etkinliğin sahibi olan organizatör etkinliği güncelleyebilir")
        void organizerRole_UpdateEvent_WhenOwner_ShouldReturn200() throws Exception {
                UUID eventId = UUID.randomUUID();
                given(securityService.isEventOrganizer(eventId)).willReturn(true);

                LocalDateTime start = LocalDateTime.now().plusDays(5);
                EventUpdateRequestDto dto = EventUpdateRequestDto.builder()
                                .name("Updated Concert")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .venueId(UUID.randomUUID())
                                .build();

                EventResponseDto responseDto = EventResponseDto.builder()
                                .id(eventId)
                                .name("Updated Concert")
                                .build();
                given(eventService.updateEvent(eq(eventId), any())).willReturn(responseDto);

                mockMvc.perform(put("/api/v1/events/{id}", eventId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.name", is("Updated Concert")));
        }

        // ─── PUT /api/v1/venues/{id} ─────────────────────────────────────────────────

        @Test
        @DisplayName("401 Unauthorized: Anonim kullanıcı PUT /api/v1/venues/{id} ile mekan güncelleyemez")
        void anonymousUser_UpdateVenue_ShouldReturn401() throws Exception {
                UUID venueId = UUID.randomUUID();
                VenueUpdateRequestDto dto = VenueUpdateRequestDto.builder()
                                .name("Updated Venue")
                                .city("Istanbul")
                                .address("Address")
                                .build();

                mockMvc.perform(put("/api/v1/venues/{id}", venueId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @WithMockUser(username = "organizer2@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: Mekanın sahibi olmayan organizatör mekanı güncelleyemez")
        void organizerRole_UpdateVenue_WhenNotOwner_ShouldReturn403() throws Exception {
                UUID venueId = UUID.randomUUID();
                given(securityService.isVenueOwner(venueId)).willReturn(false);

                VenueUpdateRequestDto dto = VenueUpdateRequestDto.builder()
                                .name("Updated Venue")
                                .city("Istanbul")
                                .address("Address")
                                .build();

                mockMvc.perform(put("/api/v1/venues/{id}", venueId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer1@example.com", roles = { "ORGANIZER" })
        @DisplayName("200 OK: Mekanın sahibi olan organizatör mekanı güncelleyebilir")
        void organizerRole_UpdateVenue_WhenOwner_ShouldReturn200() throws Exception {
                UUID venueId = UUID.randomUUID();
                given(securityService.isVenueOwner(venueId)).willReturn(true);

                VenueUpdateRequestDto dto = VenueUpdateRequestDto.builder()
                                .name("Updated Venue")
                                .city("Istanbul")
                                .address("Address")
                                .capacity(1000)
                                .build();

                VenueResponseDto responseDto = VenueResponseDto.builder()
                                .id(venueId)
                                .name("Updated Venue")
                                .capacity(1000)
                                .build();
                given(venueService.updateVenue(eq(venueId), any())).willReturn(responseDto);

                mockMvc.perform(put("/api/v1/venues/{id}", venueId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.name", is("Updated Venue")));
        }

        // ═════════════════════════════════════════════════════════════════════════════
        // Aşama 4.5: Topluluk Tabanlı Güvenlik & Fraud Bildirim (Event Reporting RBAC)
        // ═════════════════════════════════════════════════════════════════════════════

        // ─── POST /api/v1/events/{id}/reports ────────────────────────────────────────

        @Test
        @DisplayName("401 Unauthorized: Anonim kullanıcı POST /api/v1/events/{id}/reports ile şikayet bildiremez")
        void anonymousUser_ReportEvent_ShouldReturn401() throws Exception {
                UUID eventId = UUID.randomUUID();
                EventReportCreateRequestDto dto = EventReportCreateRequestDto.builder()
                                .reason(ReportReason.FAKE_EVENT)
                                .description("Fraud alert")
                                .build();

                mockMvc.perform(post("/api/v1/events/{id}/reports", eventId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("201 Created: Giriş yapmış USER POST /api/v1/events/{id}/reports ile şikayet bildirebilir")
        void userRole_ReportEvent_ShouldReturn201() throws Exception {
                UUID eventId = UUID.randomUUID();
                EventReportCreateRequestDto dto = EventReportCreateRequestDto.builder()
                                .reason(ReportReason.FAKE_EVENT)
                                .description("Fraud alert")
                                .build();

                EventReportResponseDto responseDto = EventReportResponseDto.builder()
                                .id(UUID.randomUUID())
                                .eventId(eventId)
                                .reason(ReportReason.FAKE_EVENT)
                                .status(ReportStatus.PENDING)
                                .build();
                given(eventReportService.reportEvent(eq(eventId), any(), eq("user@example.com"))).willReturn(responseDto);

                mockMvc.perform(post("/api/v1/events/{id}/reports", eventId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.payload.status", is("PENDING")));
        }

        @Test
        @WithMockUser(username = "organizer@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: ORGANIZER rolü POST /api/v1/events/{id}/reports ile şikayet bildiremez (Yalnızca USER/ADMIN)")
        void organizerRole_ReportEvent_ShouldReturn403() throws Exception {
                UUID eventId = UUID.randomUUID();
                EventReportCreateRequestDto dto = EventReportCreateRequestDto.builder()
                                .reason(ReportReason.FAKE_EVENT)
                                .description("Competitor fraud attempt")
                                .build();

                mockMvc.perform(post("/api/v1/events/{id}/reports", eventId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(dto)))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        // ─── GET /api/v1/events/{id}/reports ─────────────────────────────────────────

        @Test
        @DisplayName("401 Unauthorized: Anonim kullanıcı GET /api/v1/events/{id}/reports ile raporları göremez")
        void anonymousUser_GetReports_ShouldReturn401() throws Exception {
                UUID eventId = UUID.randomUUID();

                mockMvc.perform(get("/api/v1/events/{id}/reports", eventId))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.errorCode", is("1006")));
        }

        @Test
        @WithMockUser(username = "user@example.com", roles = { "USER" })
        @DisplayName("403 Forbidden: USER rolü GET /api/v1/events/{id}/reports ile raporları listeleyemez")
        void userRole_GetReports_ShouldReturn403() throws Exception {
                UUID eventId = UUID.randomUUID();
                given(securityService.isEventOrganizer(eventId)).willReturn(false);

                mockMvc.perform(get("/api/v1/events/{id}/reports", eventId))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer2@example.com", roles = { "ORGANIZER" })
        @DisplayName("403 Forbidden: Etkinliğin sahibi olmayan ORGANIZER GET /api/v1/events/{id}/reports ile raporları göremez")
        void organizerRole_GetReports_WhenNotEventOrganizer_ShouldReturn403() throws Exception {
                UUID eventId = UUID.randomUUID();
                given(securityService.isEventOrganizer(eventId)).willReturn(false);

                mockMvc.perform(get("/api/v1/events/{id}/reports", eventId))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.errorCode", is("1005")));
        }

        @Test
        @WithMockUser(username = "organizer1@example.com", roles = { "ORGANIZER" })
        @DisplayName("200 OK: Etkinliğin sahibi olan ORGANIZER GET /api/v1/events/{id}/reports ile raporları listeleyebilir")
        void organizerRole_GetReports_WhenEventOrganizer_ShouldReturn200() throws Exception {
                UUID eventId = UUID.randomUUID();
                given(securityService.isEventOrganizer(eventId)).willReturn(true);

                EventReportResponseDto reportDto = EventReportResponseDto.builder()
                                .id(UUID.randomUUID())
                                .eventId(eventId)
                                .reporterId(null) // Maskeli
                                .reason(ReportReason.VENUE_MISMATCH)
                                .status(ReportStatus.PENDING)
                                .isVerifiedBuyer(true)
                                .build();
                given(eventReportService.getReportsByEventId(eq(eventId), any()))
                                .willReturn(new PageImpl<>(List.of(reportDto)));

                mockMvc.perform(get("/api/v1/events/{id}/reports", eventId))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.content[0].reason", is("VENUE_MISMATCH")));
        }

        @Test
        @WithMockUser(username = "admin@example.com", roles = { "ADMIN" })
        @DisplayName("200 OK: ADMIN rolü GET /api/v1/events/{id}/reports ile şikayet raporlarını listeleyebilir")
        void adminRole_GetReports_ShouldReturn200() throws Exception {
                UUID eventId = UUID.randomUUID();
                EventReportResponseDto reportDto = EventReportResponseDto.builder()
                                .id(UUID.randomUUID())
                                .eventId(eventId)
                                .reason(ReportReason.FAKE_EVENT)
                                .status(ReportStatus.PENDING)
                                .build();
                given(eventReportService.getReportsByEventId(eq(eventId), any()))
                                .willReturn(new PageImpl<>(List.of(reportDto)));

                mockMvc.perform(get("/api/v1/events/{id}/reports", eventId))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.content[0].reason", is("FAKE_EVENT")));
        }
}
