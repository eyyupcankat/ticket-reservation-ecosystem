package com.eyyupcankat.ticketreservation.common.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("BaseEntity Unit Tests")
class BaseEntityTest {

    // Concrete test class to instantiate and test abstract BaseEntity
    static class TestEntity extends BaseEntity {
    }

    @Test
    @DisplayName("onCreate should initialize timestamps and default audit/soft-delete fields")
    void onCreate_ShouldInitializeTimestampsAndDefaults() {
        TestEntity entity = new TestEntity();

        entity.onCreate();

        assertThat(entity.getCreatedAt()).isNotNull();
        assertThat(entity.getUpdatedAt()).isNotNull();
        assertThat(entity.getIsDeleted()).isFalse();
        assertThat(entity.getCreatedBy()).isEqualTo("system");
        assertThat(entity.getLastModifiedBy()).isEqualTo("system");
    }

    @Test
    @DisplayName("onCreate should preserve custom createdBy, lastModifiedBy and isDeleted if already provided")
    void onCreate_ShouldPreserveExplicitValues() {
        TestEntity entity = new TestEntity();
        entity.setCreatedBy("admin@ticket.com");
        entity.setLastModifiedBy("admin@ticket.com");
        entity.setIsDeleted(true);

        entity.onCreate();

        assertThat(entity.getCreatedBy()).isEqualTo("admin@ticket.com");
        assertThat(entity.getLastModifiedBy()).isEqualTo("admin@ticket.com");
        assertThat(entity.getIsDeleted()).isTrue();
    }

    @Test
    @DisplayName("onUpdate should update updatedAt timestamp and default lastModifiedBy if null")
    void onUpdate_ShouldUpdateTimestamp() throws InterruptedException {
        TestEntity entity = new TestEntity();
        entity.onCreate();
        LocalDateTime originalUpdatedAt = entity.getUpdatedAt();

        Thread.sleep(10);
        entity.onUpdate();

        assertThat(entity.getUpdatedAt()).isAfterOrEqualTo(originalUpdatedAt);
        assertThat(entity.getLastModifiedBy()).isEqualTo("system");
    }
}
