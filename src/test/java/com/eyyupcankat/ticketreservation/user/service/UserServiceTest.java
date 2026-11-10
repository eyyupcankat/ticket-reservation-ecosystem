package com.eyyupcankat.ticketreservation.user.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.UserRoleUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.mapper.UserMapper;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * UserServiceImpl için JUnit 5 + Mockito Unit Testleri.
 *
 * <p>Test felsefesi:
 * - @ExtendWith(MockitoExtension): Spring context başlatılmaz → Hızlı, izole testler.
 * - BDDMockito (given/when/then): Davranış tabanlı okunabilir senaryo yazımı.
 * - Her test tek bir iş kuralını doğrular (SRP).
 * - Hem başarılı (happy path) hem hata (sad path) senaryoları kapsamlıdır.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("UserService Unit Tests")
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserMapper userMapper;

    @InjectMocks
    private UserServiceImpl userService;

    private UUID userId;
    private User userEntity;
    private UserResponseDto userResponseDto;
    private UserCreateRequestDto createRequestDto;

    /**
     * Her test öncesi ortak test verilerini hazırlar.
     * @BeforeEach: JUnit 5'in test metodları arasındaki state izolasyonunu sağlar.
     */
    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();

        userEntity = User.builder()
                .email("test@example.com")
                .password("pass123")
                .role(Role.USER)
                .build();
        userEntity.setId(userId);
        userEntity.setCreatedAt(LocalDateTime.now());
        userEntity.setUpdatedAt(LocalDateTime.now());

        userResponseDto = UserResponseDto.builder()
                .id(userId)
                .email("test@example.com")
                .role(Role.USER)
                .isVerified(false)
                .build();

        createRequestDto = UserCreateRequestDto.builder()
                .email("test@example.com")
                .password("pass123")
                .build();
    }

    // ─── createUser ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("createUser: Email daha önce kayıtlı değilse kullanıcı başarıyla oluşturulur")
    void createUser_WhenEmailIsUnique_ShouldCreateAndReturnDto() {
        // GIVEN
        // Email mevcut değil → existsByEmailIgnoreCase false döner
        given(userRepository.existsByEmailIgnoreCase("test@example.com")).willReturn(false);
        // Mapper: DTO → Entity
        given(userMapper.toEntity(createRequestDto)).willReturn(userEntity);
        // Repository kayıt
        given(userRepository.save(userEntity)).willReturn(userEntity);
        // Mapper: Entity → ResponseDto
        given(userMapper.toResponseDto(userEntity)).willReturn(userResponseDto);

        // WHEN
        UserResponseDto result = userService.createUser(createRequestDto);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getEmail()).isEqualTo("test@example.com");
        assertThat(result.getRole()).isEqualTo(Role.USER);

        verify(userRepository).existsByEmailIgnoreCase("test@example.com");
        verify(userRepository).save(userEntity);
        verify(userMapper).toResponseDto(userEntity);
    }

    @Test
    @DisplayName("createUser: Email zaten kayıtlıysa USER_ALREADY_EXISTS fırlatılır")
    void createUser_WhenEmailAlreadyExists_ShouldThrowBaseException() {
        // GIVEN: Email daha önce kayıtlı
        given(userRepository.existsByEmailIgnoreCase("test@example.com")).willReturn(true);

        // WHEN + THEN
        assertThatThrownBy(() -> userService.createUser(createRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException be = (BaseException) ex;
                    assertThat(be.getMessageType()).isEqualTo(MessageType.USER_ALREADY_EXISTS);
                });

        // Kayıt yapılmamış olmalı
        verify(userRepository, never()).save(any());
        verify(userMapper, never()).toEntity(any());
    }

    // ─── getUserById ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("getUserById: Mevcut ID ile kullanıcı başarıyla getirilir")
    void getUserById_WhenUserExists_ShouldReturnDto() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userMapper.toResponseDto(userEntity)).willReturn(userResponseDto);

        // WHEN
        UserResponseDto result = userService.getUserById(userId);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(userId);

        verify(userRepository).findById(userId);
    }

    @Test
    @DisplayName("getUserById: Olmayan ID ile USER_NOT_FOUND fırlatılır")
    void getUserById_WhenUserNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> userService.getUserById(userId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException be = (BaseException) ex;
                    assertThat(be.getMessageType()).isEqualTo(MessageType.USER_NOT_FOUND);
                });
    }

    // ─── getUserByEmail ───────────────────────────────────────────────────────────

    @Test
    @DisplayName("getUserByEmail: Mevcut email ile kullanıcı başarıyla getirilir")
    void getUserByEmail_WhenUserExists_ShouldReturnDto() {
        // GIVEN
        given(userRepository.findByEmailIgnoreCase("test@example.com"))
                .willReturn(Optional.of(userEntity));
        given(userMapper.toResponseDto(userEntity)).willReturn(userResponseDto);

        // WHEN
        UserResponseDto result = userService.getUserByEmail("test@example.com");

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getEmail()).isEqualTo("test@example.com");
    }

    @Test
    @DisplayName("getUserByEmail: Olmayan email ile USER_NOT_FOUND fırlatılır")
    void getUserByEmail_WhenUserNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(userRepository.findByEmailIgnoreCase("missing@example.com"))
                .willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> userService.getUserByEmail("missing@example.com"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.USER_NOT_FOUND));
    }

    // ─── getAllUsers ───────────────────────────────────────────────────────────────

    @Test
    @DisplayName("getAllUsers: Kullanıcılar sayfalı olarak başarıyla listelenir")
    void getAllUsers_ShouldReturnPagedDtos() {
        // GIVEN
        PageRequest pageable = PageRequest.of(0, 10);
        Page<User> userPage = new PageImpl<>(List.of(userEntity), pageable, 1);
        given(userRepository.findAll(pageable)).willReturn(userPage);
        given(userMapper.toResponseDto(userEntity)).willReturn(userResponseDto);

        // WHEN
        Page<UserResponseDto> result = userService.getAllUsers(pageable);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getEmail()).isEqualTo("test@example.com");
    }

    // ─── deleteUser ───────────────────────────────────────────────────────────────

    @Test
    @DisplayName("deleteUser: Mevcut ID ile kullanıcı başarıyla soft-delete edilir")
    void deleteUser_WhenUserExists_ShouldCallDelete() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));

        // WHEN
        userService.deleteUser(userId);

        // THEN: @SQLDelete sayesinde fiziksel silme değil is_deleted=true yapılır
        verify(userRepository).findById(userId);
        verify(userRepository).delete(userEntity);
    }

    @Test
    @DisplayName("deleteUser: Olmayan ID ile USER_NOT_FOUND fırlatılır")
    void deleteUser_WhenUserNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> userService.deleteUser(userId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.USER_NOT_FOUND));

        // delete() çağrılmamalı
        verify(userRepository, never()).delete(any());
    }

    // ─── verifyUser ───────────────────────────────────────────────────────────────

    @Test
    @DisplayName("verifyUser: Mevcut kullanıcı başarıyla onaylanır ve isVerified=true döner")
    void verifyUser_WhenUserExists_ShouldSetVerifiedTrueAndReturnDto() {
        // GIVEN
        userEntity.setVerified(false);
        User verifiedUser = User.builder()
                .email(userEntity.getEmail())
                .password(userEntity.getPassword())
                .role(userEntity.getRole())
                .isVerified(true)
                .build();
        verifiedUser.setId(userId);

        UserResponseDto verifiedResponseDto = UserResponseDto.builder()
                .id(userId)
                .email(userEntity.getEmail())
                .role(userEntity.getRole())
                .isVerified(true)
                .build();

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.save(userEntity)).willReturn(verifiedUser);
        given(userMapper.toResponseDto(verifiedUser)).willReturn(verifiedResponseDto);

        // WHEN
        UserResponseDto result = userService.verifyUser(userId);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.isVerified()).isTrue();
        assertThat(userEntity.isVerified()).isTrue();

        verify(userRepository).findById(userId);
        verify(userRepository).save(userEntity);
    }

    @Test
    @DisplayName("verifyUser: Olmayan ID ile USER_NOT_FOUND fırlatılır")
    void verifyUser_WhenUserNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> userService.verifyUser(userId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.USER_NOT_FOUND));

        verify(userRepository, never()).save(any());
    }

    // ─── updateUser ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("updateUser: Mevcut kullanıcı profil bilgileri başarıyla güncellenir")
    void updateUser_WhenUserExists_ShouldUpdateAndReturnDto() {
        UserUpdateRequestDto updateDto = UserUpdateRequestDto.builder()
                .name("Updated Name")
                .phoneNumber("+905559876543")
                .build();

        UserResponseDto responseDto = UserResponseDto.builder()
                .id(userId)
                .email(userEntity.getEmail())
                .name("Updated Name")
                .phoneNumber("+905559876543")
                .role(userEntity.getRole())
                .build();

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.save(userEntity)).willReturn(userEntity);
        given(userMapper.toResponseDto(userEntity)).willReturn(responseDto);

        UserResponseDto result = userService.updateUser(userId, updateDto);

        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo("Updated Name");
        verify(userMapper).updateEntityFromDto(updateDto, userEntity);
        verify(userRepository).save(userEntity);
    }

    @Test
    @DisplayName("updateUser: Kullanıcı bulunamazsa USER_NOT_FOUND fırlatılır")
    void updateUser_WhenUserNotFound_ShouldThrowBaseException() {
        UserUpdateRequestDto updateDto = UserUpdateRequestDto.builder()
                .name("Updated Name")
                .build();

        given(userRepository.findById(userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> userService.updateUser(userId, updateDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.USER_NOT_FOUND));

        verify(userRepository, never()).save(any());
    }

    // ─── updateUserRole ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("updateUserRole: Kullanıcının rolü başarıyla değiştirilir")
    void updateUserRole_WhenUserExists_ShouldUpdateRoleAndReturnDto() {
        UserRoleUpdateRequestDto roleDto = UserRoleUpdateRequestDto.builder()
                .role(Role.ORGANIZER)
                .build();

        UserResponseDto responseDto = UserResponseDto.builder()
                .id(userId)
                .email(userEntity.getEmail())
                .role(Role.ORGANIZER)
                .build();

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.save(userEntity)).willReturn(userEntity);
        given(userMapper.toResponseDto(userEntity)).willReturn(responseDto);

        UserResponseDto result = userService.updateUserRole(userId, roleDto);

        assertThat(result).isNotNull();
        assertThat(result.getRole()).isEqualTo(Role.ORGANIZER);
        assertThat(userEntity.getRole()).isEqualTo(Role.ORGANIZER);
        verify(userRepository).save(userEntity);
    }

    @Test
    @DisplayName("updateUserRole: Kullanıcı bulunamazsa USER_NOT_FOUND fırlatılır")
    void updateUserRole_WhenUserNotFound_ShouldThrowBaseException() {
        UserRoleUpdateRequestDto roleDto = UserRoleUpdateRequestDto.builder()
                .role(Role.ADMIN)
                .build();

        given(userRepository.findById(userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> userService.updateUserRole(userId, roleDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.USER_NOT_FOUND));

        verify(userRepository, never()).save(any());
    }

    // ─── suspendUser ────────────────────────────────────────────────────────────

    @Test
    @DisplayName("suspendUser: Kullanıcı hesabı başarıyla askıya alınır")
    void suspendUser_WhenUserExists_ShouldUpdateSuspensionAndReturnDto() {
        UserResponseDto responseDto = UserResponseDto.builder()
                .id(userId)
                .email(userEntity.getEmail())
                .isSuspended(true)
                .build();

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.save(userEntity)).willReturn(userEntity);
        given(userMapper.toResponseDto(userEntity)).willReturn(responseDto);

        UserResponseDto result = userService.suspendUser(userId, true);

        assertThat(result).isNotNull();
        assertThat(result.isSuspended()).isTrue();
        assertThat(userEntity.isSuspended()).isTrue();
        verify(userRepository).save(userEntity);
    }

    @Test
    @DisplayName("suspendUser: Kullanıcı bulunamazsa USER_NOT_FOUND fırlatılır")
    void suspendUser_WhenUserNotFound_ShouldThrowBaseException() {
        given(userRepository.findById(userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> userService.suspendUser(userId, true))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.USER_NOT_FOUND));

        verify(userRepository, never()).save(any());
    }
}

