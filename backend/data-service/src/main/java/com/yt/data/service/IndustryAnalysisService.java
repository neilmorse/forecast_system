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
import java.util.regex.Pattern;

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
        return query(jwt,scope,month,region,family,page,size,teaching,null,null);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result query(Jwt jwt, long scope, String month, String region, String family, int page, int size, boolean teaching,String city,String industry) {
        authorization.check(jwt, Long.toString(scope), teaching ? AuthorizationClient.Action.TEACHING_ANALYSIS : AuthorizationClient.Action.QUERY_RESULT);
        ImportQueryService.requirePage(page, size);
        if (month != null && !month.matches("[0-9]{4}-(0[1-9]|1[0-2])")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "月份须为 YYYY-MM");
        }
        Result result = new Result();
        Map<String,Pattern> terms = mentionPatterns(publications.dictionaryTerms(scope));
        Set<String> companies = new HashSet<>();
        Map<Long, DisplayPolicy> policies = teaching
                ? sourcePolicies.teachingPolicies(scope).stream().collect(Collectors.toMap(policy -> policy.sourceId, policy -> policy))
                : projection.policies(scope);
        Set<List<String>> names = new HashSet<>();
        Set<List<String>> repeated = new HashSet<>();
        long total = publications.countVisible(scope);
        long start = (page - 1L) * size;
        for (long offset = 0; offset < total; offset += 100) {
            List<Long> ids = publications.findVisibleIds(scope, offset, 100);
            Map<Long, List<Classification>> labels = publications.classifications(scope, ids).stream()
                    .collect(Collectors.groupingBy(label -> label.publicationId));
            Set<Long> sampleEvidence = publications.findAcceptanceEvidenceIds(scope, ids);
            for (PublicationProjection row : projection.projectPage(scope, ids, policies, false, sampleEvidence)) {
                Item item = new Item(row, labels.getOrDefault(row.id, Collections.emptyList()));
                List<String> name = item.visibleName();
                if (name != null && !names.add(name)) repeated.add(name);
                String date = row.fields.get("publishedOn");
                String period = date == null ? "日期未知" : date.substring(0, 7);
                String workCity=row.fields.get("workCity");
                String category=row.fields.get("industryCategory");
                result.filterOptions.collect(row, item.jobFamily, date == null ? null : period);
                if (industry != null && !industry.equals(category)) continue;
                if (city!=null && !city.equals(workCity)) continue;
                if ((month != null && !month.equals(period)) || (region != null && !region.equals(row.fields.get("region")))
                        || (family != null && !family.equals(item.jobFamily))) continue;
                item.matchMentions(terms);
                item.mentions.forEach(label -> result.skillMentions.merge(label,1L,Long::sum));
                if (workCity!=null && !workCity.trim().isEmpty()) result.workCities.merge(workCity,1L,Long::sum);
                if (category!=null && !category.trim().isEmpty()) result.industries.merge(category,1L,Long::sum);
                if (date!=null) {
                    Map<String,Long> periodSkills=result.monthlySkills.computeIfAbsent(period,key->new TreeMap<>());
                    item.skills.forEach(label -> periodSkills.merge(label,1L,Long::sum));
                }
                if (result.publicationCount >= start && result.items.size() < size) result.items.add(item);
                result.publicationCount++;
                if (item.collaboration != null) {
                    result.collaborationReviewed++;
                    if (item.collaboration.equals("AI_REQUIRED")) result.collaborationRequired++;
                }
                String count = row.fields.get("headcount");
                if (count == null) result.missingHeadcountCount++;
                else result.sum = result.sum.add(new BigInteger(count));
                String company = row.fields.get("companyName");
                if (company != null && !company.trim().isEmpty()) companies.add(company.trim());
                String area = row.fields.get("region");
                if (area != null && !area.isEmpty()) result.regions.merge(area, 1L, Long::sum);
                if (date != null) result.familyDays.computeIfAbsent(item.jobFamily, k -> new TreeMap<>())
                        .merge(date.substring(0, 10), 1L, Long::sum);
                result.trend.merge(period, 1L, Long::sum);
                item.skills.forEach(skill -> result.skills.merge(skill, 1L, Long::sum));
            }
        }
        for (Item item : result.items) item.possibleDuplicate = repeated.contains(item.visibleName());
        result.companyCount = companies.size();
        return result;
    }

    private static Map<String,Pattern> mentionPatterns(List<Map<String,String>> terms) {
        Map<String,Set<String>> aliases=new HashMap<>();
        for (Map<String,String> entry:terms)
            aliases.computeIfAbsent(entry.get("label"),key->new TreeSet<>(String.CASE_INSENSITIVE_ORDER)).add(entry.get("term"));
        Map<String,Pattern> patterns=new HashMap<>();
        aliases.forEach((label,names)->patterns.put(label,Pattern.compile("(?<![A-Za-z0-9_])(?:"
                + names.stream().map(Pattern::quote).collect(Collectors.joining("|")) + ")(?![A-Za-z0-9_])",Pattern.CASE_INSENSITIVE)));
        return patterns;
    }

    public static final class FilterOptions {
        public final Set<String> regions = new TreeSet<>();
        public final Set<String> cities = new TreeSet<>();
        public final Set<String> industries = new TreeSet<>();
        public final Set<String> jobFamilies = new TreeSet<>();
        public final Set<String> months = new TreeSet<>(Collections.reverseOrder());

        private void collect(PublicationProjection row, String family, String month) {
            add(regions, row.fields.get("region"));
            add(cities, row.fields.get("workCity"));
            add(industries, row.fields.get("industryCategory"));
            add(jobFamilies, family);
            add(months, month);
        }

        private static void add(Set<String> options, String value) {
            if (value != null && !value.trim().isEmpty()) options.add(value);
        }
    }

    public static final class Result {
        public final FilterOptions filterOptions = new FilterOptions();
        public final Map<String,Long> workCities=new TreeMap<>();
        public final Map<String,Long> industries=new TreeMap<>();
        public final Map<String,Long> skillMentions=new TreeMap<>();
        public final Map<String,Map<String,Long>> monthlySkills=new TreeMap<>();
        public long publicationCount;
        public long companyCount;
        public long collaborationReviewed;
        public long collaborationRequired;
        public final Map<String, Long> regions = new TreeMap<>();
        public final Map<String, Map<String, Long>> familyDays = new TreeMap<>();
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

        public final Set<String> mentions=new TreeSet<>();
        private void matchMentions(Map<String,Pattern> terms) {
            StringJoiner visibleText=new StringJoiner("\n");
            for(String field:Arrays.asList("jobTitle","descriptionExcerpt","skillRequirements","toolRequirements","engineeringCapabilities")) {
                String text=fields.get(field);
                if(text!=null)visibleText.add(text);
            }
            String text=visibleText.toString();
            terms.forEach((label,pattern)->{if(pattern.matcher(text).find())mentions.add(label);});
        }

        public boolean possibleDuplicate;
        private String collaboration;
        private List<String> visibleName() {
            String company = fields.get("companyName"), title = fields.get("jobTitle");
            return company == null || title == null ? null : Arrays.asList(company.trim(), title.trim());
        }

        Item(PublicationProjection row, List<Classification> labels) {
            id = Long.toString(row.id);
            fields = row.fields;
            sources = row.sources;
            for (Classification label : labels) {
                if (("AI_REQUIRED".equals(label.kind) || "AI_ABSENT".equals(label.kind)) && fields.get(label.label) != null)
                    collaboration = label.kind;
                if ("EXTRACTED_SKILL".equals(label.kind) && fields.get(label.fieldCode)!=null) skills.add(label.label);
                if ("SKILL".equals(label.kind) && fields.get("skillRequirements") != null) skills.add(label.label);
                if ("JOB_FAMILY".equals(label.kind) && fields.get("jobTitle") != null) jobFamily = label.label;
            }
        }
    }
}
