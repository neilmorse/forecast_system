package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.service.CampusReports;
import com.yt.data.service.ReportPdf;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
@RequestMapping("/api/scopes/{scope}/reports")
public class CampusReportController {
    private final CampusReports reports;
    private final ReportPdf pdf;
    public CampusReportController(CampusReports reports,ReportPdf pdf) {this.reports=reports;this.pdf=pdf;}
    @GetMapping
    public List<Map<String,Object>> list(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope) {return reports.list(jwt,scope);}
    @PostMapping
    public Map<String,Object> create(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) {return reports.create(jwt,scope,body);}
    @PutMapping("/{id}")
    public Map<String,Object> update(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long id,@RequestBody JsonNode body) {return reports.update(jwt,scope,id,body);}
    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long id) {
        return download(pdf.render(reports.download(jwt,scope,id)),MediaType.APPLICATION_PDF,"report-"+id+".pdf");
    }
    @GetMapping("/export")
    public ResponseEntity<byte[]> ledger(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope) {
        StringBuilder csv=new StringBuilder("\uFEFF报告编号,标题,版本,编制人,审核人,发布时间,依据发布编号\r\n");
        for(Map<String,Object> row:reports.published(jwt,scope)) {
            StringJoiner fields=new StringJoiner(",");
            for(String key:Arrays.asList("id","title","version","authorId","reviewerId","publishedAt","publicationId")) {
                String v=row.get(key).toString();
                if(v.trim().matches("(?s)^[=+@-].*")) v="'"+v;
                fields.add("\""+v.replace("\"","\"\"")+"\"");
            }
            csv.append(fields).append("\r\n");
        }
        return download(csv.toString().getBytes(StandardCharsets.UTF_8),MediaType.parseMediaType("text/csv;charset=UTF-8"),"campus-results.csv");
    }
    private ResponseEntity<byte[]> download(byte[] data,MediaType type,String name) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+name+"\"").body(data);
    }
}
