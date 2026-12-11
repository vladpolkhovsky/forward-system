package by.forward.forward_system.core.web.rest;

import by.forward.forward_system.core.services.messager.BotNotificationService;
import by.forward.forward_system.core.services.ui.UserUiService;
import lombok.AllArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/push")
@AllArgsConstructor
public class WebPushRestController {

    private final UserUiService userUiService;

    private final BotNotificationService botNotificationService;

    @GetMapping(value = "/get-bot-code", consumes = MediaType.ALL_VALUE)
    private ResponseEntity<BotCode> getBotCode() {
        return ResponseEntity.ok(new BotCode(botNotificationService.getCode(userUiService.getCurrentUserId())));
    }

    public record BotCode(String botCode) {

    }
}
