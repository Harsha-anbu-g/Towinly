package com.towinly.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.towinly.auth.security.JwtUtil;
import com.towinly.block.entity.UserBlock;
import com.towinly.common.entity.User;
import com.towinly.common.enums.*;
import com.towinly.common.service.EmailService;
import com.towinly.common.service.S3Service;
import com.towinly.connection.entity.Connection;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.family.entity.FamilyAlert;
import com.towinly.family.entity.FamilyDelegatedPower;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.entity.FamilyPowerRequest;
import com.towinly.family.entity.FamilyStandingControl;
import com.towinly.feedback.entity.Feedback;
import com.towinly.geocoding.GeocodingService;
import com.towinly.geocoding.dto.GeoResult;
import com.towinly.messaging.entity.Message;
import com.towinly.need.entity.Need;
import com.towinly.need.entity.NeedApplication;
import com.towinly.notification.service.ExpoPushService;
import com.towinly.passon.dto.SealedItemRequest;
import com.towinly.passon.entity.Keyholder;
import com.towinly.passon.entity.PassOnItem;
import com.towinly.passon.entity.PassOnSettings;
import com.towinly.passon.service.SealedBoxService;
import com.towinly.profile.entity.ElderProfile;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.report.entity.Report;
import com.towinly.reunion.entity.Reunion;
import com.towinly.reunion.entity.ReunionGuest;
import com.towinly.review.entity.Review;
import com.towinly.streak.entity.UserStreak;
import com.towinly.trust.entity.TrustProgressionLog;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Asks for every address the server has, as every kind of member, over a database that holds one of
 * everything. The list comes from Spring itself, so an address added tomorrow is asked for as well.
 */
@SpringBootTest(properties = {"llm.api-key=", "embeddings.api-key=", "twilio.account-sid=", "posthog.api-key=",
        "app.mail.brevo-api-key=", "app.admin.email="})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class EveryPageDbTest {

    private static final String PASSWORD = "A-real-pass-123";
    private static final String PASSWORD_HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);
    private static final Pattern VARIABLE = Pattern.compile("([a-z-]+)/\\{(\\w+)}");
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired MockMvc mvc;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapping;
    @Autowired JwtUtil jwtUtil;
    @Autowired EntityManager db;
    @Autowired TransactionTemplate transactions;
    @Autowired SealedBoxService sealedBox;

    @MockitoBean GeocodingService geocoding;
    @MockitoBean S3Service storage;
    @MockitoBean EmailService email;
    @MockitoBean ExpoPushService push;

    @BeforeEach
    void nothingLeavesThisMachine() {
        when(geocoding.forwardGeocode(any(), any())).thenReturn(Optional.of(new GeoResult(45.5, -73.6, "Montreal")));
        when(storage.uploadPhoto(any(), any())).thenReturn("https://example.test/photo.jpg");
        when(storage.presignedUrl(any())).thenAnswer(call -> call.getArgument(0));
        when(storage.uploadDocument(any(), any())).thenReturn("https://example.test/id.pdf");
    }

    @Test
    void everyPageOpensForEveryKindOfMember() throws Exception {
        World world = new World();
        Set<String> broken = new TreeSet<>();
        Set<String> neverOpened = new TreeSet<>();
        for (Address address : addresses(true)) {
            boolean opened = false;
            for (var member : world.members.entrySet()) {
                for (String path : paths(address, world)) {
                    for (Map<String, String> query : queries(address)) {
                        MockHttpServletRequestBuilder ask = request(HttpMethod.GET, path);
                        query.forEach(ask::param);
                        int status = call(ask, address, member.getKey(), member.getValue(), broken);
                        opened |= status == 200;
                    }
                }
            }
            if (!opened) neverOpened.add(address.pattern);
        }
        assertThat(broken).as("addresses that failed, and for whom").isEmpty();
        assertThat(neverOpened).as("addresses nobody could open: give World what they need").isEmpty();
    }

    @Test
    void noButtonBreaksForAnyKindOfMember() throws Exception {
        Set<String> broken = new TreeSet<>();
        for (Address address : addresses(false)) {
            World world = new World();
            for (var member : world.members.entrySet()) {
                for (String path : paths(address, world)) {
                    for (Map<String, Object> body : bodies(address, world)) {
                        call(write(address, path, body), address, member.getKey(), member.getValue(), broken);
                    }
                }
            }
        }
        assertThat(broken).as("addresses that failed, and for whom").isEmpty();
    }

    private int call(MockHttpServletRequestBuilder ask, Address address, String who, User member, Set<String> broken) {
        if (member != null) ask.header("Authorization", "Bearer " + jwtUtil.generateToken(member.getId().toString(),
                member.getEmail(), member.getRole().name(), member.getTokenVersion(), true));
        // Each call comes from its own address, so the limits per address do not hide the pages behind them.
        ask.with(sent -> {
            sent.setRemoteAddr("10." + ThreadLocalRandom.current().nextInt(256) + "." + ThreadLocalRandom.current().nextInt(256) + ".7");
            return sent;
        });
        String problem;
        int status = 500;
        try {
            MvcResult result = mvc.perform(ask).andReturn();
            status = result.getResponse().getStatus();
            problem = status + " " + result.getResolvedException();
        } catch (Exception e) {
            problem = e.toString();
        }
        // 502 is the honest answer when an SOS reached nobody.
        boolean sosReachedNobody = status == 502 && address.pattern.equals("/api/emergency/sos");
        if (status >= 500 && !sosReachedNobody) {
            broken.add(address.method + " " + address.pattern + " as " + who + ": "
                    + problem.substring(0, Math.min(200, problem.length())).replaceAll("[0-9a-f-]{36}", "..."));
        }
        return status;
    }

    private record Address(RequestMethod method, String pattern, HandlerMethod handler) {}

    private List<Address> addresses(boolean reading) {
        List<Address> all = new ArrayList<>();
        mapping.getHandlerMethods().forEach((info, handler) -> {
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPatternValues()) {
                if (!pattern.startsWith("/api")) continue;
                for (RequestMethod method : methods.isEmpty() ? Set.of(RequestMethod.GET) : methods) {
                    if ((method == RequestMethod.GET) == reading) all.add(new Address(method, pattern, handler));
                }
            }
        });
        all.sort(Comparator.comparing(Address::pattern).thenComparing(Address::method));
        assertThat(all).hasSizeGreaterThan(20);
        return all;
    }

    private static List<String> paths(Address address, World world) {
        List<String> paths = List.of(address.pattern);
        while (paths.get(0).contains("{")) {
            List<String> next = new ArrayList<>();
            for (String path : paths) {
                Matcher variable = VARIABLE.matcher(path);
                assertThat(variable.find()).as(path).isTrue();
                for (UUID id : world.idsFor(variable.group(1), variable.group(2))) {
                    next.add(path.substring(0, variable.start(2) - 1) + id + path.substring(variable.end()));
                }
            }
            paths = next;
        }
        return paths;
    }

    private static List<Map<String, String>> queries(Address address) {
        Map<String, String> needed = new HashMap<>();
        List<Map<String, String>> all = new ArrayList<>();
        for (MethodParameter parameter : address.handler.getMethodParameters()) {
            RequestParam param = parameter.getParameterAnnotation(RequestParam.class);
            if (param == null) continue;
            parameter.initParameterNameDiscovery(new DefaultParameterNameDiscoverer());
            String name = param.name().isEmpty() ? parameter.getParameterName() : param.name();
            List<String> values = values(parameter.getParameterType());
            if (param.required() && param.defaultValue().equals(ValueConstants.DEFAULT_NONE)) needed.put(name, values.get(0));
            else values.forEach(value -> all.add(new HashMap<>(Map.of(name, value))));
        }
        all.forEach(query -> query.putAll(needed));
        all.add(needed);
        return all;
    }

    private static List<String> values(Class<?> type) {
        if (type.isEnum()) return Arrays.stream(type.getEnumConstants()).map(value -> ((Enum<?>) value).name()).toList();
        if (type == boolean.class || type == Boolean.class) return List.of("true", "false");
        if (type == LocalDate.class) return List.of(LocalDate.now().toString());
        if (type == String.class) return List.of("Montreal");
        return List.of("0", "1");
    }

    private static MockHttpServletRequestBuilder write(Address address, String path, Map<String, Object> body) throws Exception {
        HttpMethod method = address.method.asHttpMethod();
        boolean file = Arrays.stream(address.handler.getMethodParameters())
                .anyMatch(parameter -> parameter.getParameterType() == MultipartFile.class);
        if (file) return multipart(method, path).file(new MockMultipartFile("file", "photo.jpg", "image/jpeg", new byte[] {1, 2, 3}));
        return request(method, path).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
    }

    /** Likely bodies: yes and no, each choice of a list, and every person where the body names somebody. */
    private static List<Map<String, Object>> bodies(Address address, World world) {
        Class<?> type = Arrays.stream(address.handler.getMethodParameters())
                .filter(parameter -> parameter.hasParameterAnnotation(RequestBody.class))
                .map(MethodParameter::getParameterType).findFirst().orElse(null);
        if (type == null) return List.of(Map.of());
        List<Field> fields = Arrays.stream(type.getDeclaredFields()).filter(f -> !Modifier.isStatic(f.getModifiers())).toList();
        boolean namesSomebody = fields.stream().anyMatch(f -> f.getType() == UUID.class || f.getGenericType().getTypeName().contains("UUID"));
        int choices = fields.stream().filter(f -> f.getType().isEnum()).mapToInt(f -> f.getType().getEnumConstants().length).max().orElse(1);
        if (fields.stream().anyMatch(f -> f.getType() == Boolean.class || f.getType() == boolean.class)) choices = Math.max(2, choices);
        List<User> people = new ArrayList<>();
        people.add(null);
        if (namesSomebody) people.addAll(world.people.subList(0, 6));
        Set<Map<String, Object>> all = new LinkedHashSet<>();
        for (User person : people) {
            for (int choice = 0; choice < choices; choice++) {
                for (User parent : new User[] {null, world.elder}) {
                    Map<String, Object> body = new LinkedHashMap<>();
                    for (Field field : fields) body.put(field.getName(), value(field, choice, person, parent, world));
                    all.add(body);
                }
            }
        }
        return List.copyOf(all);
    }

    private static Object value(Field field, int choice, User person, User parent, World world) {
        String name = field.getName();
        Class<?> type = field.getType();
        if (name.equals("onBehalfOfElderId")) return parent == null ? null : parent.getId();
        if (name.equals("needId")) return choice % 2 == 0 ? world.ids.get("need").get(NeedStatus.COMPLETED.ordinal()) : null;
        if (name.equals("contentId")) return person == null ? null : world.ids.get("item").get(choice);
        if (type == UUID.class) return person == null ? null : person.getId();
        if (field.getGenericType().getTypeName().contains("UUID")) {
            return person == null ? List.of() : List.of(person.getId(), world.helper.getId(), world.both.getId(), world.daughter.getId());
        }
        if (type.isEnum()) return type.getEnumConstants()[choice % type.getEnumConstants().length];
        if (Collection.class.isAssignableFrom(type)) return List.of();
        if (type.isArray()) return List.of("Tamil");
        if (type == boolean.class || type == Boolean.class) return choice % 2 == 0;
        if (type == LocalDate.class) return "1950-02-03";
        if (type == Double.class || type == double.class) return 45.5;
        if (type != String.class) return name.equals("age") ? 70 : name.equals("inactivityDays") ? 3 : 2;
        String lower = name.toLowerCase();
        if (lower.equals("newpassword")) return "B-real-pass-456";
        if (lower.contains("password")) return PASSWORD;
        if (lower.contains("phone")) return "+1514" + ThreadLocalRandom.current().nextInt(2_000_000, 10_000_000);
        if (lower.contains("email")) return world.elder.getEmail();
        if (lower.equals("identifier")) return world.cousin.getEmail();
        if (lower.equals("side")) return "family";
        if (lower.equals("token")) return "ExponentPushToken[" + UUID.randomUUID() + "]";
        if (lower.equals("username")) return "page" + UUID.randomUUID().toString().substring(0, 8);
        return lower.endsWith("url") ? null : "Montreal";
    }

    /** One of everything the database can hold, around one elder, one helper, one of both, one family member and one admin. */
    private class World {
        final Map<String, List<UUID>> ids = new TreeMap<>();
        final List<User> people = new ArrayList<>();
        final Map<String, User> members = new LinkedHashMap<>();
        User elder, helper, both, daughter, admin, remembered, cousin;

        World() {
            transactions.executeWithoutResult(tx -> {
                everybody();
                friendships();
                requests();
                family();
                passOn();
                reunions();
                safety();
            });
            for (User owner : List.of(elder, both)) {
                SealedItemRequest sealed = new SealedItemRequest();
                sealed.setLabel("House papers");
                sealed.setBody("In the desk");
                sealed.setKindHint(SealedKind.PAPERS);
                ids.get("item").add(sealedBox.add(owner.getId(), sealed).id());
            }
            ids.values().forEach(list -> list.add(UUID.randomUUID()));
            members.put("ELDER", elder);
            members.put("HELPER", helper);
            members.put("BOTH", both);
            members.put("FAMILY", daughter);
            members.put("ADMIN", admin);
            members.put("nobody", null);
        }

        /** The ids an address like needs/{needId} or users/{id} can carry, or all of them for a new kind. */
        List<UUID> idsFor(String before, String variable) {
            String name = variable.equals("id") ? before : variable.toLowerCase();
            if (name.equals("profile") || name.matches("(other|blocked)?(user|owner|helper|elder).*")) name = "user";
            for (var kind : ids.entrySet()) if (name.contains(kind.getKey())) return kind.getValue();
            return ids.values().stream().flatMap(List::stream).toList();
        }

        private <T> T add(String kind, T row, Function<T, UUID> id) {
            db.persist(row);
            ids.computeIfAbsent(kind, k -> new ArrayList<>()).add(id.apply(row));
            return row;
        }

        private void add(Object row) {
            db.persist(row);
        }

        private User person(UserRole role) {
            String name = "page" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            User user = add("user", User.builder().email(name + "@example.test").username(name).fullName("Member " + role)
                    .passwordHash(PASSWORD_HASH).role(role).emailVerified(true)
                    .locationLat(new BigDecimal("45.50")).locationLng(new BigDecimal("-73.56")).city("Montreal").build(), User::getId);
            people.add(user);
            if (role == UserRole.ELDER || role == UserRole.BOTH) {
                add(ElderProfile.builder().user(user).name("Margaret").age(78).bio("Gardener").interests(new String[] {"Tea"})
                        .languages(new String[] {"Tamil"}).build());
            }
            if (role == UserRole.HELPER || role == UserRole.BOTH) {
                add(HelperProfile.builder().user(user).name("Ethan").age(24).bio("Student").skillsOffered(new String[] {"Errands"})
                        .languages(new String[] {"English"}).build());
            }
            return user;
        }

        private void everybody() {
            elder = person(UserRole.ELDER);
            helper = person(UserRole.HELPER);
            both = person(UserRole.BOTH);
            daughter = person(UserRole.FAMILY);
            admin = person(UserRole.ADMIN);
            remembered = person(UserRole.ELDER);
            cousin = person(UserRole.FAMILY);
            for (User checked : List.of(helper, both)) {
                checked.setVerificationStatus(checked == helper ? VerificationStatus.PENDING : VerificationStatus.VERIFIED);
                checked.setIdDocumentUrl("https://example.test/id.pdf");
            }
            for (User user : List.of(elder, both)) {
                add(UserStreak.builder().userId(user.getId()).currentStreak(3).longestStreak(5).lastCheckinDate(LocalDate.now().minusDays(1)).build());
            }
        }

        private Connection friends(User a, User b, ConnectionType type, ConnectionStatus status) {
            Connection friendship = add("connection", Connection.builder().userA(a).userB(b).initiatedBy(b).type(type).status(status)
                    .currentTrustLevel(TrustLevel.TRUSTED).bankedTrustLevel(TrustLevel.VERIFIED)
                    .isPausedBy(status == ConnectionStatus.PAUSED ? a : null).sharedWithFamily(true).requestMessage("Hello").build(), Connection::getId);
            for (MessageChannel channel : MessageChannel.values()) {
                add("message", Message.builder().connection(friendship).sender(a).content("Tea tomorrow?").channel(channel).build(), Message::getId);
                add("message", Message.builder().connection(friendship).sender(b).actedBy(daughter).content("Yes").channel(channel).build(), Message::getId);
            }
            add(TrustProgressionLog.builder().connection(friendship).fromLevel(TrustLevel.DISCOVERED).toLevel(TrustLevel.MESSAGING)
                    .confirmedBy(a).actedBy(daughter).note("First call").build());
            return friendship;
        }

        private void friendships() {
            Connection main = friends(elder, helper, ConnectionType.SERVICE, ConnectionStatus.ACTIVE);
            main.setCurrentTrustLevel(TrustLevel.VERIFIED);
            main.setConfirmActedByA(daughter);
            friends(elder, both, ConnectionType.PEER, ConnectionStatus.ACTIVE);
            friends(both, helper, ConnectionType.SERVICE, ConnectionStatus.PAUSED);
            friends(elder, daughter, ConnectionType.FAMILY, ConnectionStatus.ACTIVE);
            friends(daughter, helper, ConnectionType.FAMILY, ConnectionStatus.ACTIVE);
            for (ConnectionType type : ConnectionType.values()) {
                for (ConnectionStatus status : ConnectionStatus.values()) {
                    if (type == ConnectionType.PEER) friends(elder, person(UserRole.ELDER), type, status);
                    else if (type == ConnectionType.SOCIAL) friends(both, person(UserRole.HELPER), type, status);
                    else if (type == ConnectionType.SERVICE) friends(remembered, status == ConnectionStatus.PENDING ? helper
                            : status == ConnectionStatus.ACTIVE ? both : person(UserRole.HELPER), type, status);
                    else friends(person(UserRole.ELDER), daughter, type, status);
                }
            }
        }

        private void requests() {
            for (User owner : List.of(elder, both)) {
                for (NeedStatus status : NeedStatus.values()) {
                    Need need = add("need", Need.builder().elder(owner).actedBy(owner == elder ? daughter : null).title("A walk")
                            .category(NeedCategory.COMPANIONSHIP).description("In the park").status(status)
                            .locationLat(new BigDecimal("45.50")).locationLng(new BigDecimal("-73.56")).build(), Need::getId);
                    boolean taken = status == NeedStatus.ASSIGNED || status == NeedStatus.COMPLETED;
                    add(NeedApplication.builder().need(need).helper(helper).message("I can come")
                            .status(taken ? ApplicationStatus.ACCEPTED : ApplicationStatus.PENDING).build());
                    if (owner == elder) add(NeedApplication.builder().need(need).helper(both)
                            .status(taken ? ApplicationStatus.REJECTED : ApplicationStatus.WITHDRAWN).build());
                    if (status == NeedStatus.COMPLETED) {
                        add("review", Review.builder().reviewer(owner).reviewee(helper).need(need).actedBy(daughter).rating(5)
                                .tags(List.of("Kind")).comment("On time").build(), Review::getId);
                    }
                }
            }
            add("review", Review.builder().reviewer(helper).reviewee(elder).actedBy(daughter).rating(4).build(), Review::getId);
            add("review", Review.builder().reviewer(elder).reviewee(both).actedBy(daughter).rating(1).safetyConcern(true).build(), Review::getId);
            add("review", Review.builder().reviewer(daughter).reviewee(helper).actedBy(daughter).rating(5).build(), Review::getId);
            add("review", Review.builder().reviewer(both).reviewee(daughter).actedBy(daughter).rating(5).build(), Review::getId);
        }

        private void family() {
            FamilyLinkStatus[] states = FamilyLinkStatus.values();
            User[] parents = {elder, both, remembered, person(UserRole.ELDER)};
            FamilyLinkStatus[] order = {FamilyLinkStatus.ACTIVE, FamilyLinkStatus.PENDING, FamilyLinkStatus.REVOKED, FamilyLinkStatus.DECLINED};
            assertThat(order).containsExactlyInAnyOrder(states);
            for (int i = 0; i < order.length; i++) {
                add("link", FamilyLink.builder().elder(parents[i]).familyUser(daughter).initiatedBy(parents[i]).relationship("Daughter")
                        .isPrimary(i == 0).status(order[i]).build(), FamilyLink::getId);
            }
            add("link", FamilyLink.builder().elder(elder).familyUser(person(UserRole.FAMILY)).initiatedBy(elder).relationship("Son")
                    .status(FamilyLinkStatus.ACTIVE).build(), FamilyLink::getId);
            add(FamilyDelegatedPower.builder().elder(elder).familyUser(daughter).power(DelegatedPower.MANAGE_HELP_REQUESTS).build());
            for (PowerRequestStatus status : PowerRequestStatus.values()) {
                add("request", FamilyPowerRequest.builder().elder(elder).familyUser(daughter).power(DelegatedPower.ADVANCE_TRUST)
                        .status(status).build(), FamilyPowerRequest::getId);
            }
            for (FamilyStandingState state : FamilyStandingState.values()) {
                add(FamilyStandingControl.builder().familyUser(daughter).state(state)
                        .elderConnection(friends(elder, person(UserRole.HELPER), ConnectionType.SERVICE, ConnectionStatus.ACTIVE)).build());
            }
            for (FamilyAlertType type : FamilyAlertType.values()) {
                add(FamilyAlert.builder().elder(elder).type(type.name()).body("Something happened.").build());
            }
        }

        private void passOn() {
            for (User owner : List.of(elder, both, remembered)) {
                for (PassOnAudience audience : PassOnAudience.values()) {
                    add("item", PassOnItem.builder().owner(owner).kind(PassOnKind.STORY).title("The bakery").body("We opened at five.")
                            .audience(audience).audienceUser(audience == PassOnAudience.PERSON ? helper : null).build(), PassOnItem::getId);
                }
                for (PassOnRelease release : PassOnRelease.values()) {
                    add("item", PassOnItem.builder().owner(owner).kind(PassOnKind.LETTER).title("For you").body("Thank you.")
                            .audience(PassOnAudience.PERSON).audienceUser(daughter).releaseWhen(release).build(), PassOnItem::getId);
                }
                add(PassOnSettings.builder().ownerId(owner.getId()).approvalsNeeded((short) 2).keyholderTarget((short) 3)
                        .armedAt(LocalDateTime.now().minusDays(9)).coolingOffUntil(LocalDateTime.now().minusDays(2)).build());
            }
            db.flush();
            db.createNativeQuery("UPDATE passon_settings SET released_at = now() WHERE owner_id = :owner")
                    .setParameter("owner", remembered.getId()).executeUpdate();
            for (User holder : List.of(helper, both, daughter)) {
                add("keyholder", Keyholder.builder().owner(elder).keyholder(holder).status(KeyholderStatus.ACTIVE).build(), Keyholder::getId);
            }
            for (KeyholderStatus status : KeyholderStatus.values()) {
                add("keyholder", Keyholder.builder().owner(both).status(status)
                        .keyholder(status == KeyholderStatus.INVITED ? helper : person(UserRole.HELPER)).build(), Keyholder::getId);
            }
        }

        private void reunions() {
            for (ReunionStep step : ReunionStep.values()) {
                boolean planned = step != ReunionStep.WISH && step != ReunionStep.ORGANISER;
                boolean byFamily = step.ordinal() % 2 == 0;
                Reunion reunion = add("reunion", Reunion.builder().elder(step == ReunionStep.STOPPED ? both : elder)
                        .organiser(planned ? (byFamily ? daughter : helper) : null)
                        .organiserKind(planned ? (byFamily ? ReunionOrganiserKind.FAMILY : ReunionOrganiserKind.HELPER) : null)
                        .institution("Class of 1968").venue("The hall").plannedOn("2 May").step(step).build(), Reunion::getId);
                for (ReunionGuestState state : ReunionGuestState.values()) {
                    if (state.ordinal() > 1 && step != ReunionStep.DAY) continue;
                    add("guest", ReunionGuest.builder().reunion(reunion).name("Ruth").state(state).build(), ReunionGuest::getId);
                }
            }
        }

        private void safety() {
            for (User owner : List.of(elder, both)) {
                add("contact", EmergencyContact.builder().elder(owner).name("Ravi").phone("+15145550123").relationship("Son").build(), EmergencyContact::getId);
            }
            add("report", Report.builder().reporter(elder).reportedUser(helper).reason("Rude").build(), Report::getId);
            add("report", Report.builder().reporter(daughter).reportedUser(elder).reason("Story").contentType(ReportedContent.PASSON_ITEM)
                    .contentId(ids.get("item").get(0)).build(), Report::getId);
            for (User blocker : List.of(elder, helper, both, daughter)) {
                User gone = person(blocker == helper ? UserRole.ELDER : UserRole.HELPER);
                add(UserBlock.builder().blocker(blocker).blocked(gone).build());
                add(UserBlock.builder().blocker(gone).blocked(blocker).build());
            }
            add(Feedback.builder().name("Sam").message("Lovely").ratingOverall(5).build());
        }
    }
}
