package com.schemasentry.connection;

import com.schemasentry.auth.AuthenticatedUser;
import com.schemasentry.connection.ConnectionDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/connections")
public class ConnectionController {

    private final ConnectionService connectionService;

    public ConnectionController(ConnectionService connectionService) {
        this.connectionService = connectionService;
    }

    @GetMapping
    public List<ConnectionDto> list(@AuthenticationPrincipal AuthenticatedUser user,
                                    @PathVariable UUID projectId) {
        return connectionService.list(user, projectId);
    }

    @PostMapping
    public ResponseEntity<ConnectionDto> create(@AuthenticationPrincipal AuthenticatedUser user,
                                                @PathVariable UUID projectId,
                                                @Valid @RequestBody CreateConnectionRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(connectionService.create(user, projectId, req));
    }

    @PatchMapping("/{connId}")
    public ConnectionDto update(@AuthenticationPrincipal AuthenticatedUser user,
                                @PathVariable UUID projectId,
                                @PathVariable UUID connId,
                                @Valid @RequestBody UpdateConnectionRequest req) {
        return connectionService.update(user, projectId, connId, req);
    }

    @DeleteMapping("/{connId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUser user,
                                       @PathVariable UUID projectId,
                                       @PathVariable UUID connId) {
        connectionService.delete(user, projectId, connId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{connId}/test")
    public ConnectionTestResult test(@AuthenticationPrincipal AuthenticatedUser user,
                                     @PathVariable UUID projectId,
                                     @PathVariable UUID connId) {
        return connectionService.test(user, projectId, connId);
    }

    @PostMapping("/{connId}/snapshot")
    public ResponseEntity<SchemaSnapshotDto> snapshot(@AuthenticationPrincipal AuthenticatedUser user,
                                                      @PathVariable UUID projectId,
                                                      @PathVariable UUID connId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(connectionService.captureSnapshot(user, projectId, connId));
    }

    @GetMapping("/{connId}/schema")
    public SchemaSnapshotDto latestSchema(@AuthenticationPrincipal AuthenticatedUser user,
                                          @PathVariable UUID projectId,
                                          @PathVariable UUID connId) {
        return connectionService.getLatestSchema(user, projectId, connId);
    }
}
