package com.yt.data.controller;

import com.yt.data.controller.PublicationDtoMapper.PublicationView;
import com.yt.data.service.ImportQueryService.Page;
import com.yt.data.service.PublicationQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.yt.data.controller.ImportWriteController.requirePositive;

@RestController
@RequestMapping("/api/scopes/{scopeId}/recruitment-publications")
public class PublicationController {
    private final PublicationQueryService publications;
    private final PublicationDtoMapper dto;

    public PublicationController(PublicationQueryService publications, PublicationDtoMapper dto) {
        this.publications = publications;
        this.dto = dto;
    }

    // Implements: [REQ-02] [AC-02] [AC-24] [AC-25]
    @GetMapping
    public Page<PublicationView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId,
                                      @RequestParam int page, @RequestParam int size) {
        return publications.list(jwt, requirePositive(scopeId), page, size).map(dto::toView);
    }

    @GetMapping("/{publicationId}")
    public PublicationView detail(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId,
                                  @PathVariable long publicationId) {
        return dto.toView(publications.detail(jwt, requirePositive(scopeId), requirePositive(publicationId)));
    }
}
