package com.tatkal.inventory.waitingroom.controller;

import com.tatkal.inventory.common.security.AccessGuard;
import com.tatkal.inventory.common.security.CurrentUser;
import com.tatkal.inventory.waitingroom.service.QueueSseService;
import com.tatkal.inventory.waitingroom.service.WaitingRoomService;
import com.tatkal.inventory.waitingroom.service.WaitingRoomService.QueueStatusResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/queue")
@Tag(name = "Waiting Room", description = "Authenticated virtual waiting room queue endpoints")
public class WaitingRoomController {

    public record JoinQueueRequest(@NotNull Long trainRunId, @NotBlank String classCode) {
    }

    private final WaitingRoomService waitingRoomService;
    private final QueueSseService sseService;

    public WaitingRoomController(WaitingRoomService waitingRoomService, QueueSseService sseService) {
        this.waitingRoomService = waitingRoomService;
        this.sseService = sseService;
    }

    @PostMapping("/join")
    @Operation(summary = "Join the waiting room queue for a train run and class (idempotent)")
    public QueueStatusResponse join(@Valid @RequestBody JoinQueueRequest request,
                                    HttpServletRequest httpRequest) {
        CurrentUser user = AccessGuard.requireUser(httpRequest);
        return waitingRoomService.join(user.userId(), request.trainRunId(), request.classCode());
    }

    @GetMapping("/status")
    @Operation(summary = "Get current waiting room state, position, ETA, and admission token when admitted")
    public QueueStatusResponse status(@RequestParam Long trainRunId,
                                      @RequestParam String classCode,
                                      HttpServletRequest httpRequest) {
        CurrentUser user = AccessGuard.requireUser(httpRequest);
        return waitingRoomService.status(user.userId(), trainRunId, classCode);
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to waiting room status updates over SSE (closes on admit/leave)")
    public SseEmitter stream(@RequestParam Long trainRunId,
                             @RequestParam String classCode,
                             HttpServletRequest httpRequest) {
        CurrentUser user = AccessGuard.requireUser(httpRequest);
        return sseService.openStream(user.userId(), trainRunId, classCode);
    }

    @DeleteMapping("/leave")
    @Operation(summary = "Leave the waiting room queue (always 204)")
    public ResponseEntity<Void> leave(@RequestParam Long trainRunId,
                                      @RequestParam String classCode,
                                      HttpServletRequest httpRequest) {
        CurrentUser user = AccessGuard.requireUser(httpRequest);
        waitingRoomService.leave(user.userId(), trainRunId, classCode);
        return ResponseEntity.noContent().build();
    }
}
