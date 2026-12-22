package com.towinly.connection.dto;

import com.towinly.common.enums.ConnectionType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import java.util.UUID;

@Data
public class ConnectionRequest {

    @NotNull
    private UUID targetUserId;

    private ConnectionType type = ConnectionType.SOCIAL;

    @Size(max = 2000)
    private String requestMessage;
}
