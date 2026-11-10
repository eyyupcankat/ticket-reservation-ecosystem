package com.eyyupcankat.ticketreservation.user.mapper;

import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.UserUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("UserMapper Unit Tests")
class UserMapperTest {

    private final UserMapper userMapper = Mappers.getMapper(UserMapper.class);

    @Test
    @DisplayName("toEntity should map all dto fields to entity and default role to USER")
    void toEntity_ShouldMapFields() {
        UserCreateRequestDto dto = UserCreateRequestDto.builder()
                .email("test@example.com")
                .password("secret123")
                .build();

        User entity = userMapper.toEntity(dto);

        assertThat(entity).isNotNull();
        assertThat(entity.getEmail()).isEqualTo("test@example.com");
        assertThat(entity.getPassword()).isEqualTo("secret123");
        assertThat(entity.getRole()).isEqualTo(Role.USER);
        assertThat(entity.getId()).isNull();
    }

    @Test
    @DisplayName("toResponseDto should map entity to response dto without exposing password")
    void toResponseDto_ShouldMapFields() {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        User entity = User.builder()
                .email("organizer@example.com")
                .password("superSecret")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entity.setId(id);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        UserResponseDto responseDto = userMapper.toResponseDto(entity);

        assertThat(responseDto).isNotNull();
        assertThat(responseDto.getId()).isEqualTo(id);
        assertThat(responseDto.getEmail()).isEqualTo("organizer@example.com");
        assertThat(responseDto.getRole()).isEqualTo(Role.ORGANIZER);
        assertThat(responseDto.isVerified()).isTrue();
        assertThat(responseDto.getCreatedAt()).isEqualTo(now);
        assertThat(responseDto.getUpdatedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("toResponseDtoList should map entity list to response dto list")
    void toResponseDtoList_ShouldMapList() {
        User entity = User.builder()
                .email("user1@example.com")
                .role(Role.USER)
                .build();
        entity.setId(UUID.randomUUID());

        List<UserResponseDto> dtoList = userMapper.toResponseDtoList(List.of(entity));

        assertThat(dtoList).hasSize(1);
        assertThat(dtoList.get(0).getEmail()).isEqualTo("user1@example.com");
    }

    @Test
    @DisplayName("updateEntityFromDto should update name and phoneNumber while preserving password and role")
    void updateEntityFromDto_ShouldUpdateFields() {
        User entity = User.builder()
                .email("user@example.com")
                .password("secret123")
                .role(Role.USER)
                .name("Old Name")
                .phoneNumber("+905550000000")
                .build();

        UserUpdateRequestDto dto = UserUpdateRequestDto.builder()
                .name("New Name")
                .phoneNumber("+905551112233")
                .build();

        userMapper.updateEntityFromDto(dto, entity);

        assertThat(entity.getName()).isEqualTo("New Name");
        assertThat(entity.getPhoneNumber()).isEqualTo("+905551112233");
        assertThat(entity.getEmail()).isEqualTo("user@example.com");
        assertThat(entity.getPassword()).isEqualTo("secret123");
        assertThat(entity.getRole()).isEqualTo(Role.USER);
    }

    @Test
    @DisplayName("Null safety tests")
    void nullSafety_ShouldReturnNull() {
        assertThat(userMapper.toEntity(null)).isNull();
        assertThat(userMapper.toResponseDto(null)).isNull();
        assertThat(userMapper.toResponseDtoList(null)).isNull();
    }
}
