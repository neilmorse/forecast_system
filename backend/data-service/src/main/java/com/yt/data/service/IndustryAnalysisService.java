package com.yt.data.service;

import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.PublicationMapper.Classification;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.PublicationQueryService.PublicationProjection;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigInteger;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class IndustryAnalysisService {
    private final AuthorizationClient authorization;
    private final PublicationMapper publications;
    private final PublicationQueryService projection;

    private final SourcePolicyMapper sourcePolicies;

    public IndustryAnalysisService(AuthorizationClient authorization, PublicationMapper publications, PublicationQueryService projection, SourcePolicyMapper sourcePolicies) {
        this.sourcePolicies = sourcePolicies;
        this.authorization = authorization;
        this.publications = publications;
        this.projection = projection;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result query(Jwt jwt, long scope, String month, String region, String family, int page, int size, boolean teaching) {
        authorization.check(jwt, Long.toString(scope), teaching ? AuthorizationClient.Action.TEACHING_ANALYSIS : AuthorizationClient.Action.QUERY_RESULT);
        ImportQueryService.requirePage(page, size);
        if (month != null && !month.matches("[0-9]{4}-(0[1-9]|1[0-2])")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "月份须为 YYYY-MM");
        }
        Result result = new Result();
        Map<Long, DisplayPolicy> policies = teaching
                ? sourcePolicies.teachingPolicies(scope).stream().collect(Collectors.toMap(policy -> policy.sourceId, policy -> policy))
                : projection.policies(scope);
        long total = publications.countVisible(scope);
        long start = (page - 1L) * size;
        for (long offset = 0; offset < total; offset += 100) {
            List<Long> ids = publications.findVisibleIds(scope, offset, 100);
            Map<Long, List<Classification>> labels = publications.classifications(scope, ids).stream()
                    .collect(Collectors.groupingBy(label -> label.publicationId));
            for (PublicationProjection row : projection.projectPage(scope, ids, policies, !teaching)) {
                Item item = new Item(row, labels.getOrDefault(row.id, Collections.emptyList()));
                String date = row.fields.get("publishedOn");
                String period = date == null ? "日期未知" : date.substring(0, 7);
                if ((month != null && !month.equals(period)) || (region != null && !region.equals(row.fields.get("region")))
                        || (family != null && !family.equals(item.jobFamily))) continue;
                if (result.publicationCount >= start && result.items.size() < size) result.items.add(item);
                result.publicationCount++;
                String count = row.fields.get("headcount");
                if (count == null) result.missingHeadcountCount++;
                else result.sum = result.sum.add(new BigInteger(count));
                result.trend.merge(period, 1L, Long::sum);
                item.skills.forEach(skill -> result.skills.merge(skill, 1L, Long::sum));
            }
        }
        return result;
    }

    public static final class Result {
        public long publicationCount;
        public long missingHeadcountCount;
        private BigInteger sum = BigInteger.ZERO;
        public String getKnownHeadcount() { return sum.toString(); }
        public final Map<String, Long> trend = new TreeMap<>();
        public final Map<String, Long> skills = new TreeMap<>();
        public final List<Item> items = new ArrayList<>();
    }

    public static final class Item {
        public final String id;
        public final Map<String, String> fields;
        public final List<Map<String, String>> sources;
        public String jobFamily = "未经审核";
        public final Set<String> skills = new TreeSet<>();

        Item(PublicationProjection row, List<Classification> labels) {
            id = Long.toString(row.id);
            fields = row.fields;
            sources = row.sources;
            for (Classification label : labels) {
                if ("SKILL".equals(label.kind) && fields.get("skillRequirements") != null) skills.add(label.label);
                if ("JOB_FAMILY".equals(label.kind) && fields.get("jobTitle") != null) jobFamily = label.label;
            }
        }
    }
}
