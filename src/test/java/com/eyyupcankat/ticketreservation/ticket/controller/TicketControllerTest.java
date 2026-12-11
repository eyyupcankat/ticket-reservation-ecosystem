package com.eyyupcankat.ticketreservation.ticket.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.ticket.dto.RefundRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.service.TicketService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TicketController MockMvc Slice Testleri.
 *
 * <p>Test Stratejisi:
 * - MockMvc standaloneSetup kullanılarak izole HTTP katmanı testi yapılır.
 * - GlobalExceptionHandler ve GlobalResponseHandler entegrasyonu ile yanıt zarflama
 *   ve hata dönüşleri gerçekçi simüle edilir.
 * - Satın alma, doğrulama (validation), hata yönetimi ve iade akışları test edilir.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("TicketController MockMvc Tests")
class TicketControllerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Mock
    private TicketService ticketService;

    @InjectMocks
    private TicketController ticketController;

    private UUID ticketId;
    private UUID userId;
    private UUID seatId;
    private UUID eventId;
    private TicketResponseDto ticketResponseDto;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();

        mockMvc = MockMvcBuilders.standaloneSetup(ticketController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();

        ticketId = UUID.randomUUID();
        userId = UUID.randomUUID();
        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();

        ticketResponseDto = TicketResponseDto.builder()
                .id(ticketId)
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .eventName("Rock Concert")
                .eventDate(LocalDateTime.now().plusDays(7))
                .venueName("Zorlu PSM")
                .seatCode("A-12")
                .purchasePrice(BigDecimal.valueOf(350.00))
                .qrCodeHash(UUID.randomUUID().toString())
                .paymentTransId("mock-trans-123")
                .status(TicketStatus.COMPLETED)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    // ─── POST /api/v1/tickets ──────────────────────────────────────────────────

    @Test
    @DisplayName("POST /tickets: Geçerli payload ile 201 CREATED ve bilet bilgisi döner")
    void purchaseTicket_WithValidPayload_ShouldReturn201() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .build();

        given(ticketService.purchaseTicket(any(TicketPurchaseRequestDto.class))).willReturn(ticketResponseDto);

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.id", is(ticketId.toString())))
                .andExpect(jsonPath("$.payload.eventName", is("Rock Concert")))
                .andExpect(jsonPath("$.payload.seatCode", is("A-12")))
                .andExpect(jsonPath("$.payload.purchasePrice", is(350.00)))
                .andExpect(jsonPath("$.payload.status", is("COMPLETED")));
    }

    @Test
    @DisplayName("POST /tickets: userId null olduğunda 400 Bad Request döner")
    void purchaseTicket_WithNullUserId_ShouldReturn400() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(null)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .build();

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message.userId").exists());
    }

    @Test
    @DisplayName("POST /tickets: seatId null olduğunda 400 Bad Request döner")
    void purchaseTicket_WithNullSeatId_ShouldReturn400() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(null)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .build();

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.seatId").exists());
    }

    @Test
    @DisplayName("POST /tickets: eventId null olduğunda 400 Bad Request döner")
    void purchaseTicket_WithNullEventId_ShouldReturn400() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(null)
                .cardToken("tok_test_card_123")
                .build();

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.eventId").exists());
    }

    @Test
    @DisplayName("POST /tickets: cardToken boş olduğunda 400 Bad Request döner")
    void purchaseTicket_WithBlankCardToken_ShouldReturn400() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("   ")
                .build();

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message.cardToken").exists());
    }

    @Test
    @DisplayName("POST /tickets: Rezerve koltuk için 409 Conflict döner")
    void purchaseTicket_WhenSeatAlreadyReserved_ShouldReturn409() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .build();

        given(ticketService.purchaseTicket(any(TicketPurchaseRequestDto.class)))
                .willThrow(new BaseException(MessageType.SEAT_ALREADY_RESERVED, "A-12"));

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.errorCode", is("4001")));
    }

    @Test
    @DisplayName("POST /tickets: Kullanıcı bulunamadığında 404 Not Found döner")
    void purchaseTicket_WhenUserNotFound_ShouldReturn404() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .build();

        given(ticketService.purchaseTicket(any(TicketPurchaseRequestDto.class)))
                .willThrow(new BaseException(MessageType.USER_NOT_FOUND, "id", userId.toString()));

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("2000")));
    }

    @Test
    @DisplayName("POST /tickets: Kilitlenmemiş (AVAILABLE) koltuk için 400 Bad Request (SEAT_NOT_LOCKED_FOR_PURCHASE) döner")
    void purchaseTicket_WhenSeatNotLocked_ShouldReturn400() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .build();

        given(ticketService.purchaseTicket(any(TicketPurchaseRequestDto.class)))
                .willThrow(new BaseException(MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE, "A-12", "AVAILABLE"));

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("4011")));
    }

    @Test
    @DisplayName("POST /tickets: IDOR ihlali durumunda 403 Forbidden döner")
    void purchaseTicket_WhenIdorViolation_ShouldReturn403() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .build();

        given(ticketService.purchaseTicket(any(TicketPurchaseRequestDto.class)))
                .willThrow(new BaseException(MessageType.ACCESS_DENIED));

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status", is(403)))
                .andExpect(jsonPath("$.errorCode", is("1005")));
    }

    @Test
    @DisplayName("POST /tickets: Optimistic Locking çakışmasında 409 Conflict (CONCURRENCY_OPTIMISTIC_LOCK) döner")
    void purchaseTicket_WhenOptimisticLockConflict_ShouldReturn409() throws Exception {
        TicketPurchaseRequestDto request = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .build();

        given(ticketService.purchaseTicket(any(TicketPurchaseRequestDto.class)))
                .willThrow(new ObjectOptimisticLockingFailureException("Seat", seatId));

        mockMvc.perform(post("/api/v1/tickets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.errorCode", is("4004")));
    }

    // ─── GET /api/v1/tickets/{id} ────────────────────────────────────────────────

    @Test
    @DisplayName("GET /tickets/{id}: Mevcut bilet 200 OK döner")
    void getTicketById_WhenExists_ShouldReturn200() throws Exception {
        given(ticketService.getTicketById(ticketId)).willReturn(ticketResponseDto);

        mockMvc.perform(get("/api/v1/tickets/{id}", ticketId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.id", is(ticketId.toString())))
                .andExpect(jsonPath("$.payload.eventName", is("Rock Concert")))
                .andExpect(jsonPath("$.payload.status", is("COMPLETED")));
    }

    @Test
    @DisplayName("GET /tickets/{id}: Olmayan bilet 404 Not Found döner")
    void getTicketById_WhenNotFound_ShouldReturn404() throws Exception {
        given(ticketService.getTicketById(ticketId))
                .willThrow(new BaseException(MessageType.TICKET_NOT_FOUND, "id", ticketId.toString()));

        mockMvc.perform(get("/api/v1/tickets/{id}", ticketId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("5000")));
    }

    // ─── GET /api/v1/tickets?userId=... ──────────────────────────────────────────

    @Test
    @DisplayName("GET /tickets?userId=...: Kullanıcıya ait biletler sayfalı döner")
    void getTicketsByUserId_ShouldReturnPagedResponse() throws Exception {
        given(ticketService.searchTickets(any(TicketFilterRequestDto.class), any()))
                .willReturn(new PageImpl<>(List.of(ticketResponseDto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/tickets")
                        .param("userId", userId.toString())
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.content[0].userId", is(userId.toString())))
                .andExpect(jsonPath("$.payload.totalElements", is(1)));
    }

    // ─── GET /api/v1/tickets?eventId=... ─────────────────────────────────────────

    @Test
    @DisplayName("GET /tickets?eventId=...: Etkinliğe ait biletler sayfalı döner")
    void getTicketsByEventId_ShouldReturnPagedResponse() throws Exception {
        given(ticketService.searchTickets(any(TicketFilterRequestDto.class), any()))
                .willReturn(new PageImpl<>(List.of(ticketResponseDto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/tickets")
                        .param("eventId", eventId.toString())
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.content[0].eventId", is(eventId.toString())))
                .andExpect(jsonPath("$.payload.totalElements", is(1)));
    }

    // ─── POST /api/v1/tickets/{id}/refund ────────────────────────────────────────

    @Test
    @DisplayName("POST /tickets/{id}/refund: Boş gövde ile COMPLETED bilet için asenkron iade başlatılır ve 202 Accepted döner")
    void initiateRefund_WithoutBody_ShouldReturn202Accepted() throws Exception {
        TicketResponseDto refundingTicket = TicketResponseDto.builder()
                .id(ticketId)
                .status(TicketStatus.REFUND_PENDING)
                .build();

        given(ticketService.initiateRefund(eq(ticketId), isNull())).willReturn(refundingTicket);

        mockMvc.perform(post("/api/v1/tickets/{id}/refund", ticketId))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is(202)))
                .andExpect(jsonPath("$.payload.id", is(ticketId.toString())))
                .andExpect(jsonPath("$.payload.status", is("REFUND_PENDING")));
    }

    @Test
    @DisplayName("POST /tickets/{id}/refund: Geçerli RefundRequestDto gövdesi ile 202 Accepted döner")
    void initiateRefund_WithValidReasonBody_ShouldReturn202Accepted() throws Exception {
        RefundRequestDto request = RefundRequestDto.builder()
                .reason("Cannot attend the event")
                .build();

        TicketResponseDto refundingTicket = TicketResponseDto.builder()
                .id(ticketId)
                .status(TicketStatus.REFUND_PENDING)
                .build();

        given(ticketService.initiateRefund(eq(ticketId), any(RefundRequestDto.class))).willReturn(refundingTicket);

        mockMvc.perform(post("/api/v1/tickets/{id}/refund", ticketId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is(202)))
                .andExpect(jsonPath("$.payload.status", is("REFUND_PENDING")));
    }

    @Test
    @DisplayName("POST /tickets/{id}/refund: 500 karakteri aşan reason ile 400 Bad Request döner")
    void initiateRefund_WithReasonExceeding500Chars_ShouldReturn400() throws Exception {
        RefundRequestDto request = RefundRequestDto.builder()
                .reason("a".repeat(501))
                .build();

        mockMvc.perform(post("/api/v1/tickets/{id}/refund", ticketId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message.reason").exists());
    }

    @Test
    @DisplayName("POST /tickets/{id}/refund: İadeye uygun olmayan bilet için 409 Conflict (TICKET_NOT_ELIGIBLE_FOR_REFUND) döner")
    void initiateRefund_WhenTicketNotEligible_ShouldReturn409() throws Exception {
        given(ticketService.initiateRefund(eq(ticketId), nullable(RefundRequestDto.class)))
                .willThrow(new BaseException(MessageType.TICKET_NOT_ELIGIBLE_FOR_REFUND,
                        ticketId.toString(), TicketStatus.USED));

        mockMvc.perform(post("/api/v1/tickets/{id}/refund", ticketId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.errorCode", is("5011")));
    }

    @Test
    @DisplayName("POST /tickets/{id}/refund: Hakedişi onaylanmış bilet için 409 Conflict (TICKET_PAYOUT_ALREADY_APPROVED) döner")
    void initiateRefund_WhenPayoutAlreadyApproved_ShouldReturn409() throws Exception {
        given(ticketService.initiateRefund(eq(ticketId), nullable(RefundRequestDto.class)))
                .willThrow(new BaseException(MessageType.TICKET_PAYOUT_ALREADY_APPROVED,
                        ticketId.toString(), "APPROVED"));

        mockMvc.perform(post("/api/v1/tickets/{id}/refund", ticketId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.errorCode", is("5012")));
    }

    @Test
    @DisplayName("POST /tickets/{id}/refund: Başlamış etkinlik bileti için 409 Conflict (EVENT_NOT_ELIGIBLE_FOR_REFUND) döner")
    void initiateRefund_WhenEventNotEligible_ShouldReturn409() throws Exception {
        given(ticketService.initiateRefund(eq(ticketId), nullable(RefundRequestDto.class)))
                .willThrow(new BaseException(MessageType.EVENT_NOT_ELIGIBLE_FOR_REFUND,
                        eventId.toString(), "Event has already started"));

        mockMvc.perform(post("/api/v1/tickets/{id}/refund", ticketId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.errorCode", is("5013")));
    }

    @Test
    @DisplayName("POST /tickets/{id}/refund: Olmayan bilet için 404 Not Found döner")
    void initiateRefund_WhenTicketNotFound_ShouldReturn404() throws Exception {
        given(ticketService.initiateRefund(eq(ticketId), nullable(RefundRequestDto.class)))
                .willThrow(new BaseException(MessageType.TICKET_NOT_FOUND, "id", ticketId.toString()));

        mockMvc.perform(post("/api/v1/tickets/{id}/refund", ticketId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("5000")));
    }
}

