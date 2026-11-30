package com.yt.data.controller;

import com.yt.data.service.PublicationQueryService.PublicationProjection;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;
import java.util.Map;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface PublicationDtoMapper {
    // Implements: [REQ-02] [AC-02] [AC-24] [AC-25]
    PublicationView toView(PublicationProjection publication);

    final class PublicationView {
        public final String id;
        public final Map<String, String> fields;
        public final List<Map<String, String>> sources;

        public PublicationView(String id, Map<String, String> fields, List<Map<String, String>> sources) {
            this.id = id;
            this.fields = fields;
            this.sources = sources;
        }
    }
}
