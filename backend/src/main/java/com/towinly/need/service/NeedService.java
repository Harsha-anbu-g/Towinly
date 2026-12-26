package com.towinly.need.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.ApplicationStatus;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.common.messaging.ConnectionEvent;
import com.towinly.common.messaging.ConnectionEventProducer;
import com.towinly.common.exception.ForbiddenException;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.seed.DemoDataSeeder;
import com.towinly.common.service.DisplayNameResolver;
import com.towinly.common.service.S3Service;
import com.towinly.common.service.TrustScoreService;
import com.towinly.common.web.PageLimits;
import com.towinly.connection.entity.Connection;
import com.towinly.common.enums.DelegatedPower;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.connection.service.PairRows;
import com.towinly.family.service.FamilyDelegationService;
import com.towinly.need.dto.ApplicantDto;
import com.towinly.need.dto.ApplyRequest;
import com.towinly.need.dto.NeedRequest;
import com.towinly.need.dto.NeedResponse;
import com.towinly.need.entity.Need;
import com.towinly.need.entity.NeedApplication;
import com.towinly.need.repository.NeedApplicationRepository;
import com.towinly.need.repository.NeedRepository;
import com.towinly.notification.service.ExpoPushService;
import com.towinly.profile.repository.ElderProfileRepository;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.reunion.service.ReunionOrganiserAccess;
import com.towinly.block.service.BlockService;
import com.towinly.common.service.CoarseLocation;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.towinly.embedding.EmbeddingIndex;
import com.towinly.review.repository.ReviewRepository;
import com.towinly.embedding.EmbeddingStore;
import com.towinly.embedding.EmbeddingText;

@Service
@RequiredArgsConstructor
public class NeedService {

    // Same bound as /needs/nearby: the open-needs feed is a browse list, not an archive.
    // SEC-07's numbers, so the three browse routes in this class cannot drift apart.
    public static final int DEFAULT_PAGE_SIZE = PageLimits.DEFAULT_PAGE_SIZE;
    static final int MAX_OPEN_REQUESTS = 20;

    private final NeedRepository needRepository;
    private final NeedApplicationRepository applicationRepository;
    private final UserRepository userRepository;
    private final ElderProfileRepository elderProfileRepository;
    private final HelperProfileRepository helperProfileRepository;
    private final S3Service s3Service;
    private final TrustScoreService trustScoreService;
    private final ConnectionRepository connectionRepository;
    private final Optional<ConnectionEventProducer> connectionEventProducer;
    private final FamilyDelegationService familyDelegationService;
    private final ExpoPushService expoPushService;
    private final BlockService blockService;
    private final EmbeddingIndex embeddingIndex;
    private final ReviewRepository reviewRepository;
    private final com.towinly.connection.service.ConnectionTypes connectionTypes;
    private final PairRows pairs;
    private final ReunionOrganiserAccess organiserAccess;
    private final OfferPushLimiter offerPushLimiter;

    @Transactional
    public NeedResponse postNeed(UUID callerId, NeedRequest request) {
        // Guardian mode: a family member the parent trusts with their help requests
        // may post one for them. The request belongs to the parent — helpers see it
        // as the parent's, it sits with the parent's other requests, and it uses the
        // parent's home address — so nothing about how it works changes. The family
        // member is simply named as the one who wrote it.
        User actedBy = null;
        UUID elderId = callerId;
        organiserAccess.holdPeople(request.getOnBehalfOfElderId() == null
                ? List.of(callerId) : List.of(callerId, request.getOnBehalfOfElderId()));
        if (request.getOnBehalfOfElderId() != null) {
            familyDelegationService.assertDelegated(
                    callerId, request.getOnBehalfOfElderId(), DelegatedPower.MANAGE_HELP_REQUESTS);
            elderId = request.getOnBehalfOfElderId();
            actedBy = getUser(callerId);
        }
        User elder = getUser(elderId);
        if (isSuspended(elder)) throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        if (elder.getRole() != UserRole.ELDER && elder.getRole() != UserRole.BOTH) {
            throw new ForbiddenException("Only an elder can ask for help.");
        }
        if (needRepository.countByElderIdAndStatus(elderId, NeedStatus.OPEN) >= MAX_OPEN_REQUESTS) {
            throw new IllegalStateException("There are already 20 open requests. Please cancel one first.");
        }

        // SEC-01: a request carries a place, so it is snapped to the same 0.02
        // degree cell as a profile before it is stored. /needs/nearby answers a
        // distance from a caller-chosen origin, so a precise point here would
        // locate the elder's home just as surely as their profile would. The
        // elder's own stored coordinate is already on the grid, and snapping is
        // idempotent, so the fallback branch costs nothing.
        // A family member posting for their parent may be anywhere: their own
        // phone's cell is not the parent's home, and the request is the parent's.
        // So an on-behalf post always uses the elder's stored position and the
        // body's coordinates are ignored.
        // Half a position is no position: it would name a place nobody is at.
        BigDecimal lat = null;
        BigDecimal lng = null;
        if (actedBy == null && request.getLocationLat() != null && request.getLocationLng() != null) {
            lat = CoarseLocation.snap(request.getLocationLat());
            lng = CoarseLocation.snapLng(request.getLocationLng());
        } else if (elder.getLocationLat() != null && elder.getLocationLng() != null) {
            lat = CoarseLocation.snap(elder.getLocationLat());
            lng = CoarseLocation.snapLng(elder.getLocationLng());
        }

        Need need = Need.builder()
                .elder(elder)
                .actedBy(actedBy)
                .title(request.getTitle())
                .category(request.getCategory())
                .description(request.getDescription())
                .schedule(request.getSchedule())
                .urgency(request.getUrgency())
                .locationLat(lat)
                .locationLng(lng)
                .build();

        Need saved = needRepository.save(need);
        embeddingIndex.refreshNeed(saved.getId(), EmbeddingText.forNeed(saved));
        return toResponse(saved, null);
    }

    @Transactional(readOnly = true)
    public List<NeedResponse> getAllOpen(UUID helperId) {
        return getAllOpen(helperId, PageRequest.of(0, DEFAULT_PAGE_SIZE));
    }

    @Transactional(readOnly = true)
    public List<NeedResponse> getAllOpen(UUID helperId, Pageable requested) {
        // SEC-07: how much of the feed one request may take is the server's decision.
        // Spring's own ceiling is 2000 rows, and every row carries an elder's name,
        // title and description. The sort is carried across untouched - only the size
        // moves - so a caller asking for 100000 gets a normal page, not an error.
        // An unpaged request asks for the whole table, which is the hole itself, so it
        // is answered with the default page rather than honoured.
        Pageable pageable = requested.isPaged()
                ? PageRequest.of(
                        PageLimits.page(requested.getPageNumber()),
                        PageLimits.size(requested.getPageSize()),
                        requested.getSort())
                : PageRequest.of(0, DEFAULT_PAGE_SIZE);
        Map<UUID, ApplicationStatus> myApps = helperApplicationMap(helperId);
        // HARD-106: a blocked elder's requests never reach this helper's feed, either way round.
        // The filter runs in the database, BEFORE the page is cut, or a page can come
        // back short (even empty) while later pages hold visible requests.
        Set<UUID> hidden = blockService.hiddenFor(helperId);
        List<Need> needs = hidden.isEmpty()
                ? needRepository.findByStatusOrderByCreatedAtDesc(NeedStatus.OPEN, pageable)
                : needRepository.findVisibleByStatus(NeedStatus.OPEN, hidden, pageable);
        Names names = namesFor(needs);
        return needs.stream()
                .map(n -> toResponse(n, null, null, myApps.get(n.getId()), names))
                .collect(Collectors.toList());
    }

    public List<NeedResponse> browseNearby(UUID helperId, Double lat, Double lng, Double radiusKm,
                                           int requestedPage, int requestedSize) {
        // SEC-07: ?size=100000&radiusKm=100000 used to hand back every open request in
        // one response - each one a named elder, a title that often says the private
        // thing itself, and a distance. The bounds are the server's, the same numbers
        // /api/discover uses. Clamped, never refused: a stale link keeps working, and
        // "?radiusKm=" (which binds to null) no longer unboxes into a 500.
        int page = PageLimits.page(requestedPage);
        int size = PageLimits.size(requestedSize);
        double radius = PageLimits.radiusKm(radiusKm);
        User helper = getUser(helperId);
        Map<UUID, ApplicationStatus> myApps = helperApplicationMap(helperId);
        double helperLat = lat != null ? lat : (helper.getLocationLat() != null ? helper.getLocationLat().doubleValue() : 0);
        double helperLng = lng != null ? lng : (helper.getLocationLng() != null ? helper.getLocationLng().doubleValue() : 0);

        Set<UUID> hidden = blockService.hiddenFor(helperId);
        List<Object[]> ranked = needRepository.findOpenNeedsWithLocation(NeedStatus.OPEN)
                .stream()
                .filter(n -> !hidden.contains(n.getElder().getId()))
                .map(n -> new Object[]{n, haversineKm(helperLat, helperLng,
                        n.getLocationLat().doubleValue(), n.getLocationLng().doubleValue())})
                .sorted((a, b) -> Double.compare((double) a[1], (double) b[1]))
                .collect(Collectors.toList());

        List<Object[]> withinRadius = ranked.stream()
                .filter(pair -> (double) pair[1] <= radius)
                .collect(Collectors.toList());

        // Sample/demo accounts must never show an empty list — if nothing is within the
        // radius, fall back to the nearest open needs so the demo always has something.
        List<Object[]> visible = (withinRadius.isEmpty() && isDemoAccount(helper)) ? ranked : withinRadius;

        // AI step 6: a request that fits this helper is worth up to MATCH_WORTH_KM of
        // closeness. The shown distance is untouched; only the order moves.
        Optional<float[]> me = embeddingIndex.profileVector(helperId);
        if (me.isPresent()) {
            Map<UUID, Double> match = embeddingIndex.similarity(EmbeddingStore.Kind.NEEDS, me.get(),
                    visible.stream().map(pair -> ((Need) pair[0]).getId()).toList());
            visible = EmbeddingIndex.byMatch(visible, match, pair -> ((Need) pair[0]).getId(), pair -> (double) pair[1]);
        }

        // A request without a place still reaches every helper, after the ones with a distance.
        List<Object[]> withoutPlace = needRepository.findOpenNeedsWithoutLocation(NeedStatus.OPEN).stream()
                .filter(n -> !hidden.contains(n.getElder().getId()))
                .map(n -> new Object[]{n, null})
                .toList();
        List<Object[]> pageSlice = Stream.concat(visible.stream(), withoutPlace.stream())
                .skip((long) page * size)
                .limit(size)
                .collect(Collectors.toList());

        Names names = namesFor(pageSlice.stream()
                .map(pair -> (Need) pair[0])
                .collect(Collectors.toList()));

        return pageSlice.stream()
                .map(pair -> {
                    Need n = (Need) pair[0];
                    return toResponse(n, (Double) pair[1], null, myApps.get(n.getId()), names);
                })
                .collect(Collectors.toList());
    }

    /**
     * The helper's own offers and jobs, newest first: withdrawn ones gone, and nothing
     * belonging to anyone blocked in either direction.
     */
    @Transactional(readOnly = true)
    public List<NeedResponse> getMyApplications(UUID helperId) {
        // SEC-04 by another route. Every row here carries the elder's title,
        // description, name and LIVE status - exactly what GET /needs/{id} now refuses
        // across a block - and the app polls this list, so a blocked helper kept
        // watching a named person's home through it: ASSIGNED says a stranger has been
        // let in, COMPLETED says when they left. So it subtracts blocks like the two
        // feeds above it, and like the applicant list the elder sees.
        //
        // The whole row goes rather than a stripped one. A block already removes this
        // pair from every other surface: the offer leaves the elder's applicant list,
        // her requests leave both feeds, the friendship leaves the connections list and
        // the chat is closed. A row kept back as an id and a status would be the only
        // trace left of a relationship that has vanished everywhere else, and both
        // clients build these rows out of the elder's own fields (title, name,
        // category), so a hollowed-out row draws as a blank line. Nothing is lost:
        // unblocking brings the offer and its history straight back.
        Set<UUID> hidden = blockService.hiddenFor(helperId);
        List<NeedApplication> applications = applicationRepository.findByHelperId(helperId).stream()
                .filter(a -> a.getStatus() != ApplicationStatus.WITHDRAWN)
                .filter(a -> !hidden.contains(a.getNeed().getElder().getId()) && !isSuspended(a.getNeed().getElder()))
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .collect(Collectors.toList());
        Names names = namesFor(applications.stream()
                .map(NeedApplication::getNeed)
                .collect(Collectors.toList()));
        return applications.stream()
                .map(a -> {
                    NeedResponse response = toResponse(a.getNeed(), null, null, a.getStatus(), names);
                    response.setMyApplicationUpdatedAt(a.getUpdatedAt());
                    return response;
                })
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Page<NeedResponse> getMyNeeds(UUID elderId, int page, int size) {
        // SEC-07, and it also stops a 500: PageRequest.of throws on a negative page or
        // a zero size, so ?page=-1 used to be an error screen on the elder's own list.
        Page<Need> needs = needRepository.findByElderIdOrderByCreatedAtDesc(
                elderId, PageRequest.of(PageLimits.page(page), PageLimits.size(size)));
        Names names = namesFor(needs.getContent());
        Map<UUID, List<ApplicantDto>> offers = offersFor(needs.getContent());
        return needs.map(n -> toResponse(n, null, offers.getOrDefault(n.getId(), List.of()), null, names));
    }

    @Transactional
    public void apply(UUID helperId, UUID needId, ApplyRequest request) {
        needRepository.findElderId(needId)
                .ifPresent(elder -> organiserAccess.holdPeople(List.of(elder, helperId)));
        needRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("need", needId));
        Need need = getNeed(needId);
        if (need.getStatus() != NeedStatus.OPEN) {
            throw new IllegalArgumentException("Need is not open for applications");
        }
        // HARD-106: an offer across a block is refused without saying why, and so is one
        // to an elder who is suspended.
        if (isSuspended(need.getElder()) || blockService.isHidden(helperId, need.getElder().getId())) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }
        // Guardian mode: the family member who looks after this parent's help
        // requests sits on the deciding side of them, so she must not also stand on
        // the answering side. Narrow on purpose — it asks about this one need's
        // owner and this one power, so an ordinary helper (who holds no power at
        // all) is never even a question, and a family member without the power can
        // still offer to help her parent like anyone else.
        if (familyDelegationService.hasPower(
                helperId, need.getElder().getId(), DelegatedPower.MANAGE_HELP_REQUESTS)) {
            throw new IllegalArgumentException(
                    "You look after this request for them, so you can't also answer it yourself.");
        }
        if (applicationRepository.existsByNeedIdAndHelperId(needId, helperId)) {
            throw new IllegalArgumentException("You have already applied to this need");
        }

        User helper = getUser(helperId);
        if (helper.getRole() == UserRole.ELDER || helperId.equals(need.getElder().getId())) {
            throw new ForbiddenException("Only a helper can offer to help with this request.");
        }
        NeedApplication application = NeedApplication.builder()
                .need(need)
                .helper(helper)
                .message(request != null ? request.getMessage() : null)
                .build();
        applicationRepository.save(application);

        // The offer is the marketplace's heartbeat, and the person it belongs
        // to is usually at home with the phone locked. Ping the elder who owns
        // the need; deferred past commit by ExpoPushService. The body names no
        // need title: titles are free text and often say the private thing
        // itself ("get to my dialysis appointment"), and a lock screen is not
        // a private place (2026-08-16 security review). The tap opens the
        // request, which is where the detail belongs.
        if (!offerPushLimiter.allows(helperId, needId)) return;
        expoPushService.sendToUser(need.getElder().getId(),
                DisplayNameResolver.resolve(elderProfileRepository, helperProfileRepository, helper),
                "offered to help with your request.",
                Map.of("type", "need", "needId", need.getId().toString()));
    }

    @Transactional
    public NeedResponse acceptHelper(UUID callerId, UUID needId, UUID helperId) {
        // Somebody deleting their account waits for this, or this waits for them.
        needRepository.findElderId(needId)
                .ifPresent(elder -> organiserAccess.holdPeople(List.of(elder, helperId)));
        // Two accepts at once must not both see the need OPEN and assign two helpers.
        needRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("need", needId));
        Need need = getNeed(needId);
        User actingFor = authorizeRequestOwner(need, callerId,
                "Only the elder who posted this need can accept a helper");
        // Guardian mode, the one thing a family member must never do: choose
        // themselves. Without this, someone trusted only with the parent's help
        // requests could write a request, offer to help with it, pick herself, and
        // mark it done — inventing a finished job, a connection to her own parent
        // and the trust that comes with it, with nobody else ever involved.
        // Who comes into your home is the parent's own decision, and a family
        // member must never be on both sides of it.
        if (actingFor != null && helperId.equals(callerId)) {
            throw new IllegalArgumentException(
                    "You can't pick yourself to help. Choosing who comes to help is theirs to decide.");
        }
        // Everything below is the elder's, never the caller's: the new connection is
        // between the elder and the helper. A family member accepting for their
        // parent must not quietly put themselves on that connection instead.
        UUID elderId = need.getElder().getId();
        // HARD-106: an application that predates a block can never be accepted
        // across it; accepting would create a connection and push a notification
        // naming the blocker to the person they blocked.
        if (blockService.isHidden(elderId, helperId)) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }
        if (need.getStatus() != NeedStatus.OPEN) {
            throw new IllegalArgumentException("Need is not open");
        }

        NeedApplication application = applicationRepository.findByNeedIdAndHelperId(needId, helperId)
                .orElseThrow(() -> new IllegalArgumentException("Application not found"));
        if (isSuspended(need.getElder()) || isSuspended(application.getHelper())) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }

        application.setStatus(ApplicationStatus.ACCEPTED);
        applicationRepository.save(application);

        applicationRepository.findByNeedId(needId).stream()
                .filter(a -> !a.getHelper().getId().equals(helperId))
                .forEach(a -> {
                    a.setStatus(ApplicationStatus.REJECTED);
                    applicationRepository.save(a);
                });

        need.setStatus(NeedStatus.ASSIGNED);

        User helper = application.getHelper();
        // The row that holds their chat is preferred; failing that, any row is reused,
        // and the rung reset below treats it as the dead row it is.
        List<Connection> pairRows = pairs.hold(elderId, helperId);
        ConnectionType type = connectionTypes.between(need.getElder(), helper, ConnectionType.SERVICE);
        Connection existing = PairRows.chat(pairRows)
                .orElseGet(() -> pairRows.isEmpty() ? null : pairRows.get(0));
        // A pause is the one non-live state that keeps its rung, because a pause is
        // reversible by design: TrustService.resumeProgression hands the same rung back
        // on one press, and the app promises nothing is lost while a friendship is
        // paused. Accepting this helper's offer is the elder asking for them again, so
        // it must not quietly wipe a ladder the two of them actually climbed.
        // A family chat whose family link has ended is not that friendship: it begins again
        // as an ordinary one, or it would stay a closed chat with no trust steps.
        boolean outgrown = existing != null
                && !ConnectionType.earnsTrust(existing.getType()) && ConnectionType.earnsTrust(type);
        boolean wasLive = existing != null && !outgrown && PairRows.lasts(existing);
        Connection connection = existing != null ? existing : Connection.builder()
                .userA(need.getElder())
                .userB(helper)
                .type(type)
                .initiatedBy(need.getElder())
                .currentTrustLevel(TrustLevel.DISCOVERED)
                .status(ConnectionStatus.ACTIVE)
                .build();
        connection.setStatus(ConnectionStatus.ACTIVE);
        connection.setIsPausedBy(null);
        // Whatever rung a dead row died on dies with it. Accepting an offer reuses the
        // one row the pair are allowed, so a PENDING, DECLINED or ENDED row used to
        // come back ACTIVE still standing where it stopped - and the rung is what opens
        // the phone number (SEC-02: ACTIVE and Phone Ready). The score head start makes
        // that a two-step harvest: a helper scoring 51 or more sends a friend request
        // that starts at Phone Ready, the elder turns it down, the helper offers on any
        // open request, and being accepted hands over her number with no ladder step
        // ever taken. Coming back is a new beginning, so it begins at the bottom.
        if (!wasLive || connection.getCurrentTrustLevel() == null) {
            connection.setCurrentTrustLevel(TrustLevel.DISCOVERED);
        }
        // The points banked before the row died go with the rung: otherwise an ended
        // helper is handed the old trust score back the moment they are accepted again.
        // Sharing with family and the old request message belonged to the old friendship too.
        if (!wasLive) {
            connection.setBankedTrustLevel(null);
            connection.setType(type);
            connection.setSharedWithFamily(false);
            connection.setRequestMessage(null);
            connection.resetConfirmations();
        }
        Connection savedConn = connectionRepository.save(connection);
        pairs.keepOnly(connection, pairRows);

        connectionEventProducer.ifPresent(p -> p.send(ConnectionEvent.builder()
                .type(ConnectionEvent.Type.REQUEST_ACCEPTED)
                .connectionId(savedConn.getId())
                .senderId(elderId)
                .recipientId(helper.getId())
                .build()));

        // Being chosen is the news a helper waits for. The name shown is the
        // elder's, never the family member who clicked accept on their behalf:
        // the connection made here is the elder's own, and the ping says so.
        expoPushService.sendToUser(helper.getId(),
                DisplayNameResolver.resolve(elderProfileRepository, helperProfileRepository, need.getElder()),
                "accepted your offer to help.",
                Map.of("type", "need_accepted",
                        "needId", need.getId().toString(),
                        "connectionId", savedConn.getId().toString()));

        Need saved = needRepository.save(need);
        embeddingIndex.refreshNeed(saved.getId(), EmbeddingText.forNeed(saved));
        NeedResponse response = toResponse(saved, null);
        trustScoreService.recalculateAll(elderId, helperId);
        return response;
    }

    @Transactional(readOnly = true)
    public NeedResponse getOne(UUID callerId, UUID needId) {
        Need need = getNeed(needId);
        // HARD-106: reading one request by its id is refused across a block, the same
        // way the feeds already drop it. Without this a blocked helper kept the id
        // from the open feed and went on reading the request and its live status.
        if (blockService.isHidden(callerId, need.getElder().getId())) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }
        // Only the posting elder may see the applicant list (names + free-text
        // messages) — and the family member they trusted to pick a helper for them,
        // who cannot choose one without reading who applied.
        boolean isOwner = need.getElder().getId().equals(callerId)
                || familyDelegationService.hasPower(
                        callerId, need.getElder().getId(), DelegatedPower.MANAGE_HELP_REQUESTS);
        return toResponse(need, null, isOwner);
    }

    @Transactional
    public void cancelNeed(UUID callerId, UUID needId) {
        needRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("need", needId));
        Need need = getNeed(needId);
        authorizeRequestOwner(need, callerId, "Only the posting elder can cancel this need");
        if (need.getStatus() == NeedStatus.COMPLETED) {
            throw new IllegalArgumentException("Cannot cancel a completed need");
        }
        need.setStatus(NeedStatus.CANCELLED);
        needRepository.save(need);
    }

    @Transactional
    public void withdrawApplication(UUID helperId, UUID needId) {
        needRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("need", needId));
        Need need = getNeed(needId);
        if (need.getStatus() != NeedStatus.OPEN) {
            throw new IllegalArgumentException("Cannot withdraw from a need that is no longer open");
        }
        NeedApplication application = applicationRepository.findByNeedIdAndHelperId(needId, helperId)
                .orElseThrow(() -> new IllegalArgumentException("No application found"));
        if (application.getStatus() != ApplicationStatus.PENDING) {
            throw new IllegalArgumentException("Can only withdraw a pending application");
        }
        applicationRepository.delete(application);
    }

    @Transactional
    public NeedResponse complete(UUID callerId, UUID needId) {
        needRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("need", needId));
        Need need = getNeed(needId);
        authorizeRequestOwner(need, callerId, "Only the posting elder can mark a need as complete");
        if (need.getStatus() != NeedStatus.ASSIGNED) {
            throw new IllegalArgumentException("Need must be assigned before it can be completed");
        }
        need.setStatus(NeedStatus.COMPLETED);
        NeedResponse response = toResponse(needRepository.save(need), null);

        applicationRepository.findByNeedId(needId).stream()
                .filter(a -> a.getStatus() == ApplicationStatus.ACCEPTED)
                .findFirst()
                .ifPresent(a -> bankTrustStep(need.getElder().getId(), a.getHelper().getId()));

        return response;
    }

    /**
     * A friendship starts counting toward both people's trust score when the elder
     * ends a help between them, at the ladder step they have reached by then
     * (TrustScoreService rule 4). The banked step is always the live step at this
     * moment: steps only move up, so a banked step above the live one can only be
     * left over from a ladder that was restarted, and must not outlive the restart.
     */
    private void bankTrustStep(UUID elderId, UUID helperId) {
        List<Connection> pairRows = pairs.hold(elderId, helperId);
        PairRows.chat(pairRows)
                .filter(c -> ConnectionType.earnsTrust(c.getType()))
                .ifPresent(c -> {
                    pairs.keepChat(c, pairRows);
                    TrustLevel live = c.getCurrentTrustLevel();
                    if (c.getBankedTrustLevel() != live) {
                        c.setBankedTrustLevel(live);
                        connectionRepository.save(c);
                    }
                });
        trustScoreService.recalculateAll(helperId, elderId);
    }

    /**
     * Who is allowed to run this request: the elder who posted it, or a family
     * member they have trusted with their help requests. Returns the family member
     * when someone is acting for the elder, and null when the elder is doing it
     * themselves — so the caller knows whether a family member is at the keyboard.
     *
     * This is the guard, and only the guard. It never writes anything on the
     * request: "written by" belongs to whoever actually wrote it (set once, in
     * postNeed), and later accepting or completing it must not rewrite that.
     *
     * The grant is re-read here on every single action rather than remembered, so
     * the moment the elder takes the power back the very next action is refused.
     */
    private User authorizeRequestOwner(Need need, UUID callerId, String refusal) {
        if (need.getElder().getId().equals(callerId)) return null;
        if (familyDelegationService.hasPower(
                callerId, need.getElder().getId(), DelegatedPower.MANAGE_HELP_REQUESTS)) {
            return getUser(callerId);
        }
        throw new IllegalArgumentException(refusal);
    }

    private boolean isSuspended(User user) {
        return Boolean.FALSE.equals(user.getIsActive());
    }

    private boolean isDemoAccount(User user) {
        return user.getEmail() != null && DemoDataSeeder.DEMO_EMAILS.contains(user.getEmail());
    }

    private Map<UUID, ApplicationStatus> helperApplicationMap(UUID helperId) {
        return applicationRepository.findByHelperId(helperId).stream()
                .collect(Collectors.toMap(a -> a.getNeed().getId(), NeedApplication::getStatus, (a, b) -> a));
    }

    private NeedResponse toResponse(Need need, Double distanceKm) {
        return toResponse(need, distanceKm, false);
    }

    private NeedResponse toResponse(Need need, Double distanceKm, boolean includeApplicants) {
        List<ApplicantDto> offers = includeApplicants
                ? offersFor(List.of(need)).getOrDefault(need.getId(), List.of()) : null;
        return toResponse(need, distanceKm, offers, null, namesFor(List.of(need)));
    }

    private record Names(Map<UUID, String> elders, Map<UUID, String> actors) {}

    /** Display names for everybody named in the list, a few queries for all of them — never one lookup per need. */
    private Names namesFor(Collection<Need> needs) {
        Set<UUID> elderIds = needs.stream()
                .map(n -> n.getElder().getId())
                .collect(Collectors.toSet());
        Map<UUID, String> elders = elderIds.isEmpty() ? Map.of()
                : elderProfileRepository.findNamesByUserIds(elderIds).stream()
                        .collect(Collectors.toMap(row -> (UUID) row[0], row -> (String) row[1]));
        return new Names(elders, DisplayNameResolver.resolveAll(elderProfileRepository, helperProfileRepository,
                needs.stream().map(Need::getActedBy).filter(Objects::nonNull).toList()));
    }

    /** The offers on each of these requests, for the elder who posted them. */
    private Map<UUID, List<ApplicantDto>> offersFor(Collection<Need> needs) {
        if (needs.isEmpty()) return Map.of();
        // HARD-106: a blocked helper's application leaves the elder's own list
        // (name, photo and message) the moment the block lands. A suspended helper's does too.
        Map<UUID, Set<UUID>> hidden = needs.stream()
                .map(n -> n.getElder().getId())
                .distinct()
                .collect(Collectors.toMap(id -> id, blockService::hiddenFor));
        List<NeedApplication> apps = applicationRepository
                .findByNeedIdIn(needs.stream().map(Need::getId).toList()).stream()
                .filter(a -> !hidden.get(a.getNeed().getElder().getId()).contains(a.getHelper().getId()))
                .filter(a -> !isSuspended(a.getHelper()))
                .collect(Collectors.toList());
        Set<UUID> helperIds = apps.stream()
                .map(a -> a.getHelper().getId())
                .collect(Collectors.toSet());
        // One query for all applicant names/photos: rows of [userId, name, photoUrl]
        Map<UUID, Object[]> helperInfo = helperIds.isEmpty() ? Map.of()
                : helperProfileRepository.findNamesAndPhotosByUserIds(helperIds).stream()
                        .collect(Collectors.toMap(row -> (UUID) row[0], row -> row));
        Map<UUID, Object[]> ratings = helperIds.isEmpty() ? Map.of()
                : reviewRepository.findRatingSummaries(helperIds).stream()
                        .collect(Collectors.toMap(row -> (UUID) row[0], row -> row, (x, y) -> x));
        return apps.stream().collect(Collectors.groupingBy(a -> a.getNeed().getId(),
                Collectors.mapping(a -> toApplicant(a, helperInfo.get(a.getHelper().getId()),
                        ratings.get(a.getHelper().getId())), Collectors.toList())));
    }

    private ApplicantDto toApplicant(NeedApplication a, Object[] info, Object[] rating) {
        User helperUser = a.getHelper();
        return ApplicantDto.builder()
                .averageRating(rating != null ? Math.round(((Number) rating[1]).doubleValue() * 10.0) / 10.0 : null)
                .reviewCount(rating != null ? ((Number) rating[2]).intValue() : 0)
                .idVerified(helperUser.getVerificationStatus() == VerificationStatus.VERIFIED)
                .phoneVerified(helperUser.isPhoneVerified())
                .memberSinceYear(helperUser.getCreatedAt() != null ? helperUser.getCreatedAt().getYear() : null)
                .helperId(helperUser.getId())
                .helperName(info != null ? (String) info[1] : DisplayNameResolver.fromUser(helperUser))
                .helperPhotoUrl(info != null ? s3Service.presignedUrl((String) info[2]) : null)
                .message(a.getMessage())
                .status(a.getStatus())
                .createdAt(a.getCreatedAt())
                .build();
    }

    private NeedResponse toResponse(Need need, Double distanceKm, List<ApplicantDto> applications,
                                    ApplicationStatus myStatus, Names names) {
        // Every help request carries the elder's name to whoever is browsing. The
        // batch lookup above only covers elders with a profile, and the fallback
        // used to be their email address — so an elder without a profile had their
        // email shown to every helper in the list.
        String elderName = names.elders().getOrDefault(
                need.getElder().getId(), DisplayNameResolver.fromUser(need.getElder()));

        return NeedResponse.builder()
                .id(need.getId())
                .elderId(need.getElder().getId())
                .elderName(elderName)
                .title(need.getTitle())
                .category(need.getCategory())
                .description(need.getDescription())
                .schedule(need.getSchedule())
                .urgency(need.getUrgency())
                .status(need.getStatus())
                .myApplicationStatus(myStatus)
                .distanceKm(distanceKm != null ? Math.round(distanceKm * 10.0) / 10.0 : null)
                .createdAt(need.getCreatedAt())
                .applications(applications)
                // Guardian mode: say plainly who wrote this for the elder. It rides on
                // every response, so a delegated request can never reach a helper
                // without the "who really wrote this" label attached. Only ever the
                // writer — accepting or completing the request later never changes it.
                .actedByName(need.getActedBy() == null ? null : names.actors().get(need.getActedBy().getId()))
                .build();
    }

    private double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        final double R = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private Need getNeed(UUID needId) {
        return needRepository.findById(needId)
                .orElseThrow(() -> new IllegalArgumentException("Need not found: " + needId));
    }

    private User getUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
    }
}
