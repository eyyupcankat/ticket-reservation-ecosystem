package com.eyyupcankat.ticketreservation.user.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * User domain REST API uç noktaları.
 *
 * <p>Mimari Kararlar:
 * - DIP: Concrete {@code UserServiceImpl} yerine {@code UserService} interface'i enjekte edilir.
 * - Controller asla entity dönmez; yalnızca DTO izolasyonu sağlanır.
 * - Dönen DTO, {@code GlobalResponseHandler} tarafından otomatik olarak
 *   {@code ControllerResponse<T>} zarfına sarılır → Controller'da ekstra wrap gerekmez.
 * - Validation: {@code @Valid} ile Jakarta Bean Validation tetiklenir;
 *   hata durumunda {@code GlobalExceptionHandler} standart {@code ApiError} döner.
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /**
     * POST /api/v1/users → Yeni kullanıcı kaydı.
     *
     * <p>{@code @Valid}: DTO içindeki {@code @NotBlank}, {@code @Email}, {@code @Size}
     * kurallarını tetikler. Geçersiz payload'da {@code MethodArgumentNotValidException}
     * fırlar ve {@code GlobalExceptionHandler} bunu 400 + alan bazlı hata mapine çevirir.
     *
     * <p>{@code @ResponseStatus(CREATED)}: Başarılı kayıtta HTTP 201 döner.
     * Varsayılan 200 yerine 201 kullanmak REST best-practice'tir.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponseDto createUser(@Valid @RequestBody UserCreateRequestDto requestDto) {
        return userService.createUser(requestDto);
    }

    /**
     * GET /api/v1/users/{id} → ID ile kullanıcı sorgulama.
     *
     * <p>{@code @PathVariable}: URL'deki {id} segmentini UUID'ye dönüştürür.
     * Geçersiz UUID formatında {@code MethodArgumentTypeMismatchException} fırlar
     * ve {@code GlobalExceptionHandler} tarafından 400 hata dönülür.
     */
    @GetMapping("/{id}")
    public UserResponseDto getUserById(@PathVariable UUID id) {
        return userService.getUserById(id);
    }

    /**
     * GET /api/v1/users/by-email?email=... → Email ile kullanıcı sorgulama.
     *
     * <p>{@code @RequestParam}: Query string parametresinden email alır.
     * Servis katmanı case-insensitive arama yapar.
     */
    @GetMapping("/by-email")
    public UserResponseDto getUserByEmail(@RequestParam String email) {
        return userService.getUserByEmail(email);
    }

    /**
     * GET /api/v1/users?page=0&size=10&sort=email,asc → Sayfalı kullanıcı listesi.
     *
     * <p>{@code Pageable}: Spring otomatik olarak query string parametrelerinden
     * (page, size, sort) bir Pageable nesnesi oluşturur.
     *
     * <p>{@code PageResponse.of()}: Spring'in Page nesnesini özel sayfa DTO'muza
     * dönüştürür → frontend tutarlı bir sayfa formatı alır.
     */
    @GetMapping
    public PageResponse<UserResponseDto> getAllUsers(Pageable pageable) {
        return PageResponse.of(userService.getAllUsers(pageable));
    }

    /**
     * DELETE /api/v1/users/{id} → Kullanıcıyı soft-delete yapar.
     *
     * <p>{@code @ResponseStatus(NO_CONTENT)}: Silme başarılıysa HTTP 204 döner
     * (body olmadan). REST convention gereği DELETE yanıtları NO_CONTENT'tir.
     *
     * <p>Altta @SQLDelete sayesinde fiziksel silme değil {@code is_deleted=true} uygulanır.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteUser(@PathVariable UUID id) {
        userService.deleteUser(id);
    }
}

