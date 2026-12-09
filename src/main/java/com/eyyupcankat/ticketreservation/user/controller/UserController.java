package com.eyyupcankat.ticketreservation.user.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantOnboardingRequestDto;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantResponseDto;
import com.eyyupcankat.ticketreservation.payment.service.SubMerchantService;
import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.UserRoleUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * User domain REST API uç noktaları.
 *
 * <p><b>Mimari Kararlar & Güvenlik (RBAC & Ownership):</b>
 * <ul>
 *   <li><b>DIP (Dependency Inversion):</b> Concrete {@code UserServiceImpl} yerine {@code UserService} interface'i enjekte edilir.</li>
 *   <li><b>DTO İzolasyonu:</b> Entity nesneleri asla dışarı açılmaz, yanıtlar {@code GlobalResponseHandler} ile zarflanır.</li>
 *   <li><b>REST Normalizasyonu:</b> URI anti-pattern'leri ({@code /by-email}) kaldırılmış; sorgulama parametreleri ({@code ?email=...}) standardına geçilmiştir.</li>
 *   <li><b>RBAC & SpEL Yetkilendirme:</b>
 *     <ul>
 *       <li>Kullanıcı oluşturma (POST) ve listeleme (GET): Yalnızca {@code ADMIN} rolü.</li>
 *       <li>Kullanıcı detay (GET /{id}) ve silme (DELETE /{id}): {@code ADMIN} veya {@code @securityService.isAccountOwner(#id)} ile hesap sahibi.</li>
 *     </ul>
 *   </li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final SubMerchantService subMerchantService;

    /**
     * POST /api/v1/users → Yeni kullanıcı kaydı oluşturur. Yalnızca sistem yöneticileri (ADMIN) erişebilir.
     *
     * @param requestDto kullanıcı oluşturma bilgileri
     * @return oluşturulan kullanıcının yanıt DTO'su
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponseDto createUser(@Valid @RequestBody UserCreateRequestDto requestDto) {
        return userService.createUser(requestDto);
    }

    /**
     * GET /api/v1/users/{id} → ID ile kullanıcı profilini getirir.
     * Yalnızca ADMIN veya ilgili hesabın sahibi erişebilir.
     *
     * @param id kullanıcı UUID
     * @return kullanıcı yanıt DTO'su
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') or @securityService.isAccountOwner(#id)")
    public UserResponseDto getUserById(@PathVariable UUID id) {
        return userService.getUserById(id);
    }

    /**
     * GET /api/v1/users?email=...&page=0&size=10 → Kullanıcıları sayfalı veya email filtresine göre listeler.
     * Yalnızca ADMIN erişebilir.
     *
     * @param email    aranacak e-posta adresi (opsiyonel)
     * @param pageable sayfalama parametreleri
     * @return sayfalanmış kullanıcı listesi
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public PageResponse<UserResponseDto> getAllUsers(
            @RequestParam(required = false) String email,
            Pageable pageable) {
        if (StringUtils.hasText(email)) {
            UserResponseDto user = userService.getUserByEmail(email);
            return PageResponse.of(new PageImpl<>(List.of(user), pageable, 1));
        }
        return PageResponse.of(userService.getAllUsers(pageable));
    }

    /**
     * DELETE /api/v1/users/{id} → Kullanıcı hesabını mantıksal (soft-delete) olarak siler.
     * Yalnızca ADMIN veya ilgili hesabın sahibi silebilir.
     *
     * @param id silinecek kullanıcı UUID
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN') or @securityService.isAccountOwner(#id)")
    public void deleteUser(@PathVariable UUID id) {
        userService.deleteUser(id);
    }

    /**
     * PATCH /api/v1/users/{id}/verify → Kullanıcı/organizatör hesabını doğrular (is_verified = true).
     * Yalnızca sistem yöneticileri (ADMIN) erişebilir.
     *
     * <p><b>Güvenlik & Rol:</b>
     * - {@code @PreAuthorize("hasRole('ADMIN')")}: Normal kullanıcılar veya organizatörlerin
     *   kendi hesaplarını veya başkalarını onaylaması engellenir (403 Forbidden).
     *
     * @param id doğrulanacak kullanıcı UUID
     * @return doğrulanmış kullanıcı yanıt DTO'su
     */
    @PatchMapping("/{id}/verify")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponseDto verifyUser(@PathVariable UUID id) {
        return userService.verifyUser(id);
    }

    /**
     * PUT /api/v1/users/{id} → Kullanıcı profil bilgilerini günceller.
     * Kullanıcı yalnızca kendi profilini veya sistem yöneticisi (ADMIN) herkesinkini güncelleyebilir.
     *
     * @param id         güncellenecek kullanıcı UUID
     * @param requestDto güncellenecek profil bilgileri
     * @return güncellenmiş kullanıcı yanıt DTO'su
     */
    @PutMapping("/{id}")
    @PreAuthorize("@securityService.isAccountOwner(#id)")
    public UserResponseDto updateUser(
            @PathVariable UUID id,
            @Valid @RequestBody UserUpdateRequestDto requestDto) {
        return userService.updateUser(id, requestDto);
    }

    /**
     * PATCH /api/v1/users/{id}/role → Kullanıcının rolünü günceller.
     * Yalnızca sistem yöneticileri (ADMIN) erişebilir.
     *
     * @param id         rolü değiştirilecek kullanıcı UUID
     * @param requestDto yeni atanacak rol bilgisi
     * @return güncellenmiş kullanıcı yanıt DTO'su
     */
    @PatchMapping("/{id}/role")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponseDto updateUserRole(
            @PathVariable UUID id,
            @Valid @RequestBody UserRoleUpdateRequestDto requestDto) {
        return userService.updateUserRole(id, requestDto);
    }

    /**
     * PATCH /api/v1/users/{id}/suspend → Kullanıcı hesabını dondurur/askıya alır veya askıyı kaldırır.
     * Yalnızca sistem yöneticileri (ADMIN) erişebilir.
     *
     * @param id        durumu değiştirilecek kullanıcı UUID
     * @param suspended opsiyonel boolean parametre (varsayılan: true)
     * @return güncellenmiş kullanıcı yanıt DTO'su
     */
    @PatchMapping("/{id}/suspend")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponseDto suspendUser(
            @PathVariable UUID id,
            @RequestParam(required = false, defaultValue = "true") boolean suspended) {
        return userService.suspendUser(id, suspended);
    }

    /**
     * POST /api/v1/users/sub-merchant → Kimliği doğrulanmış organizatör için Pazaryeri
     * (Marketplace) alt üye işyeri (Sub-Merchant KYC) kaydı oluşturur.
     *
     * <p><b>Güvenlik &amp; Mimari İlkeler:</b>
     * <ul>
     *   <li><b>RBAC:</b> Yalnızca {@code ORGANIZER} rolüne sahip kullanıcılar erişebilir
     *       ({@code @PreAuthorize("hasRole('ORGANIZER')")}).</li>
     *   <li><b>IDOR Koruması:</b> Hedef organizatör istek gövdesinden değil, doğrudan
     *       Spring Security {@link Authentication#getName()} üzerinden çözülür.</li>
     *   <li><b>KVKK &amp; Doğrulama:</b> {@code @Valid} ile TR IBAN (Mod-97), TCKN/VKN
     *       algoritması ve çapraz alan kuralları controller girişinde doğrulanır; ham
     *       kimlik/IBAN değerleri asla veritabanına yazılmaz.</li>
     * </ul>
     *
     * @param requestDto     IBAN, TCKN/VKN ve işletme bilgilerini içeren doğrulanmış istek DTO'su
     * @param authentication Spring Security kimlik doğrulama nesnesi (e-posta için)
     * @return Oluşturulan {@code subMerchantKey}, maskelenmiş KVKK alanları ve doğrulama durumu
     */
    @PostMapping("/sub-merchant")
    @PreAuthorize("hasRole('ORGANIZER')")
    public SubMerchantResponseDto onboardSubMerchant(
            @Valid @RequestBody SubMerchantOnboardingRequestDto requestDto,
            Authentication authentication) {
        return subMerchantService.onboardSubMerchant(authentication.getName(), requestDto);
    }
}
