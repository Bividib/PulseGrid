package com.pulsegrid.controlplane.notifications;

import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController @Validated
public class NotificationController {
    private final NotificationService notifications;
    public NotificationController(NotificationService notifications){this.notifications=notifications;}
    @GetMapping("/api/notifications") public NotificationService.NotificationPage list(@AuthenticationPrincipal PulseGridPrincipal p,@RequestParam(defaultValue="all") String status,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(50) int size){return notifications.list(p.userId(),"unread".equalsIgnoreCase(status),page,size);}
    @PostMapping("/api/notifications/{id}/read") @ResponseStatus(HttpStatus.NO_CONTENT) public void read(@AuthenticationPrincipal PulseGridPrincipal p,@PathVariable UUID id){notifications.markRead(p.userId(),id);}
    @PostMapping("/api/notifications/read-all") public Map<String,Integer> readAll(@AuthenticationPrincipal PulseGridPrincipal p){return Map.of("updated",notifications.markAllRead(p.userId()));}
    @DeleteMapping("/api/notifications/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@AuthenticationPrincipal PulseGridPrincipal p,@PathVariable UUID id){notifications.delete(p.userId(),id);}
    @DeleteMapping("/api/notifications") public Map<String,Integer> deleteAll(@AuthenticationPrincipal PulseGridPrincipal p){return Map.of("deleted",notifications.deleteAll(p.userId()));}
    @GetMapping("/api/notification-preferences") public NotificationService.Preferences preferences(@AuthenticationPrincipal PulseGridPrincipal p){return notifications.preferences(p.userId());}
    @PutMapping("/api/notification-preferences") public NotificationService.Preferences preferences(@AuthenticationPrincipal PulseGridPrincipal p,@Valid @RequestBody NotificationService.Preferences value){return notifications.preferences(p.userId(),value);}
}
