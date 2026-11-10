package com.eyyupcankat.ticketreservation.user.mapper;

import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.UserUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.entity.User;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

import java.util.List;

/**
 * MapStruct mapper for User entity and DTO conversions.
 */
@Mapper(
        componentModel = "spring",
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface UserMapper {

    @Mapping(target = "role", constant = "USER")
    User toEntity(UserCreateRequestDto dto);

    UserResponseDto toResponseDto(User entity);

    List<UserResponseDto> toResponseDtoList(List<User> entities);

    /**
     * DTO'dan gelen profil alanlarını var olan User entity'sine aktarır.
     * Rol ve güvenlik alanları DTO'da yer almadığı için dokunulmaz.
     *
     * @param dto  güncelleme istek verileri
     * @param user güncellenecek entity hedefi
     */
    void updateEntityFromDto(UserUpdateRequestDto dto, @MappingTarget User user);
}
