package com.payflow.notification;

import com.payflow.shared.PageQuery;
import com.payflow.shared.PageResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping(path = "/accounts/{id}/notifications", produces = MediaType.APPLICATION_JSON_VALUE)
    public PageResponse<NotificationItemResponse> notifications(
            @PathVariable UUID id, @Valid @ParameterObject PageQuery query) {
        return PageResponse.from(notificationService.list(id, query.toPageable()), NotificationItemResponse::from);
    }
}
