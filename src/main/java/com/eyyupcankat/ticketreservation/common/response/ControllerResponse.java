package com.eyyupcankat.ticketreservation.common.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.http.HttpStatus;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ControllerResponse<T> {

    private Integer status;
    private T payload;
    private Long timestamp;

    public static <T> ControllerResponse<T> ok(T payload, Integer status) {
        return ControllerResponse.<T>builder()
                .status(status)
                .payload(payload)
                .timestamp(System.currentTimeMillis())
                .build();
    }

    public static <T> ControllerResponse<T> ok(T payload) {
        return ok(payload, HttpStatus.OK.value());
    }
}
