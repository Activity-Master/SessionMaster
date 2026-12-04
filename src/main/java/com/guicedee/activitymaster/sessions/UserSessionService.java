package com.guicedee.activitymaster.sessions;

/**
 * Reactivity Migration Checklist:
 * <p>
 * [✓] One action per Mutiny.StatelessSession at a time
 * - All operations on a session are sequential
 * - No parallel operations on the same session
 * <p>
 * [✓] Pass Mutiny.StatelessSession through the chain
 * - All methods accept session as parameter
 * - Session is passed to all dependent operations
 * <p>
 * [✓] No await() usage
 * - Using reactive chains instead of blocking operations
 * <p>
 * [✓] Synchronous execution of reactive chains
 * - All reactive chains execute synchronously
 * - No fire-and-forget operations with subscribe().with()
 * <p>
 * [✓] No parallel operations on a session
 * - Not using Uni.combine().all().unis() with operations that share the same session
 * <p>
 * [✓] No session/transaction creation in libraries
 * - Sessions are passed in from the caller
 * - No sessionFactory.withTransaction() in methods
 * <p>
 * See ReactivityMigrationGuide.md for more details on these rules.
 */
import io.smallrye.mutiny.unchecked.Unchecked;
import tools.jackson.databind.type.MapType;
import com.google.common.base.Strings;
import com.google.inject.Inject;
import com.guicedee.activitymaster.fsdm.client.services.IResourceItemService;
import com.guicedee.activitymaster.fsdm.client.services.ISecurityTokenService;
import com.guicedee.activitymaster.fsdm.client.services.IActiveFlagService;
import com.guicedee.activitymaster.fsdm.client.services.builders.warehouse.base.IWarehouseCoreTable;
import com.guicedee.activitymaster.fsdm.client.services.builders.warehouse.party.IInvolvedParty;
import com.guicedee.activitymaster.fsdm.client.services.builders.warehouse.resourceitem.IResourceItem;
import com.guicedee.activitymaster.fsdm.client.services.builders.warehouse.systems.ISystems;
import com.guicedee.activitymaster.sessions.services.IUserSession;
import com.guicedee.activitymaster.sessions.services.IUserSessionService;
import com.guicedee.activitymaster.sessions.services.classifications.SessionClassifications;
import io.smallrye.mutiny.Uni;
import io.vertx.core.Vertx;
import lombok.extern.java.Log;
import org.hibernate.reactive.mutiny.Mutiny;

import java.util.HashMap;
import java.util.logging.Level;

import static com.guicedee.activitymaster.fsdm.client.services.classifications.ResourceItemTypes.JsonPacket;
import static com.guicedee.client.IGuiceContext.get;
import static com.guicedee.modules.services.jsonrepresentation.ObjectBinderKeys.DefaultObjectMapper;

/**
 * Service for managing user sessions.
 *
 * This class has been migrated to use reactive patterns with Mutiny's Uni.
 *
 * TODO: The UserSessionProvider class still uses blocking calls to interact with this service.
 * It will need to be migrated in a future step to fully leverage the reactive nature of this service.
 */
@Log
public class UserSessionService implements IUserSessionService<UserSessionService> {
    private final MapType mapType =
            get(DefaultObjectMapper).getTypeFactory().constructMapType(HashMap.class, String.class, String.class);

    @Inject
    private IResourceItemService<?> resourceItemService;

    @Inject
    private Vertx vertx;

    @Inject
    private ISecurityTokenService<?> securityTokens;

    @Inject
    private IActiveFlagService<?> activeFlags;

    // ---- Stateless twins ----

    @Override
    public Uni<IUserSession<?>> getUserSession(
            Mutiny.StatelessSession dbSession,
            IInvolvedParty<?, ?> involvedParty,
            ISystems<?, ?> system,
            java.util.UUID... identityToken) {
        return getUserSession(dbSession, involvedParty, new UserSession(), system, identityToken);
    }

    @Override
    public Uni<IUserSession<?>> getUserSession(
            Mutiny.StatelessSession dbSession,
            IInvolvedParty<?, ?> involvedParty,
            IUserSession<?> session,
            ISystems<?, ?> system,
            java.util.UUID... identityToken) {
        if (session == null && involvedParty == null) {
            return Uni.createFrom().item(session);
        }
        return involvedParty
                .findResourceItem(
                        dbSession,
                        SessionClassifications.SessionObject.toString(),
                        null,
                        system,
                        false,
                        false,
                        identityToken)
                // First-time session has no SessionObject resource item — recover the empty-result
                // NoResultException to null to drive the "create new session resource item" branch.
                .onFailure(jakarta.persistence.NoResultException.class)
                .recoverWithNull()
                .chain(resourceItem -> {
                    if (resourceItem == null) {
                        try {
                            String sessionString = get(DefaultObjectMapper).writeValueAsString(session);
                            return createNewSessionResourceItem(
                                    dbSession,
                                    involvedParty,
                                    system,
                                    sessionString,
                                    resourceItemService,
                                    identityToken,
                                    session);
                        } catch (Exception e) {
                            log.log(Level.SEVERE, "Error serializing session", e);
                            return Uni.createFrom().failure(e);
                        }
                    }
                    IResourceItem<?, ?> secondary = (IResourceItem<?, ?>) resourceItem.getSecondary();
                    return dbSession
                            .fetch(secondary)
                            .chain(loaded -> loaded.getData(dbSession, identityToken))
                            .chain(data -> {
                                String currentSessionValue = new String(data, java.nio.charset.StandardCharsets.UTF_8);
                                String sessionString =
                                        Strings.isNullOrEmpty(currentSessionValue) ? "{}" : currentSessionValue;
                                if (!("{}".equals(sessionString))) {
                                    try {
                                        HashMap<String, String> returned =
                                                get(DefaultObjectMapper).readValue(sessionString, mapType);
                                        session.getValues().putAll(returned);
                                    } catch (Throwable ioException) {
                                        log.log(Level.FINE, "Error reading incoming session", ioException);
                                    }
                                }
                                session.setResourceItemID(secondary.getId());
                                session.setDataID(secondary.getId());
                                return Uni.createFrom().item(session);
                            });
                });
    }

    private Uni<IUserSession<?>> createNewSessionResourceItem(
            Mutiny.StatelessSession dbSession,
            IInvolvedParty<?, ?> involvedParty,
            ISystems<?, ?> system,
            String sessionString,
            IResourceItemService<?> resourceItemService,
            java.util.UUID[] identityToken,
            IUserSession<?> session) {
        if (dbSession.currentTransaction() == null || !(involvedParty instanceof IWarehouseCoreTable<?, ?, ?, ?> owner))
            return Uni.createFrom().failure(new SecurityException("Transactional secured session owner required"));
        return owner.canWrite(dbSession, system, identityToken)
                .invoke(allowed -> {
                    if (!Boolean.TRUE.equals(allowed)) throw new SecurityException("Session owner write denied");
                })
                .chain(() -> resourceItemService.create(
                        dbSession,
                        JsonPacket.toString(),
                        "application/json",
                        sessionString.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        system,
                        identityToken))
                .call(ri -> grantNewSessionOwner(dbSession, involvedParty, system, ri, identityToken))
                .chain(ri -> involvedParty
                        .addResourceItem(
                                dbSession,
                                SessionClassifications.SessionObject.toString(),
                                ri,
                                "",
                                system,
                                identityToken)
                        .chain(relationshipValue -> {
                            IResourceItem<?, ?> secondary = (IResourceItem<?, ?>) relationshipValue.getSecondary();
                            return dbSession
                                    .fetch(secondary)
                                    .chain(loaded -> loaded.getDataRow(dbSession, identityToken))
                                    .map(data -> {
                                        session.setResourceItemID(secondary.getId());
                                        session.setDataID(data.getId());
                                        return session;
                                    });
                        }));
    }

    /** Only a direct, current organic owner grant can create this additional resource grant.
     * Technical/group callers retain the existing default matrix; existing resources are never backfilled. */
    private Uni<Void> grantNewSessionOwner(
            Mutiny.StatelessSession db,
            IInvolvedParty<?, ?> party,
            ISystems<?, ?> system,
            IResourceItem<?, ?> resource,
            java.util.UUID[] credentials) {
        if (credentials == null || credentials.length != 1 || credentials[0] == null)
            return Uni.createFrom().voidItem();
        String sql = """
                SELECT EXISTS (SELECT 1 FROM party.involvedpartysecuritytoken g
                  JOIN security.securitytoken t ON t.securitytokenid=g.securitytokenid AND t.enterpriseid=g.enterpriseid
                  JOIN classification.classification c ON c.classificationid=t.securitytokenclassificationid
                    AND c.enterpriseid=t.enterpriseid
                  WHERE g.involvedpartyid=:party AND g.enterpriseid=:enterprise
                    AND t.securitytoken=:credential AND c.classificationname IN ('User','Identity')
                    AND g.readallowed=1 AND g.updateallowed=1
                """;
        for (String row : java.util.List.of("g", "t", "c"))
            sql += " AND " + row + ".effectivefromdate<=statement_timestamp() AND " + row
                    + ".effectivetodate>statement_timestamp()"
                    + " AND EXISTS (SELECT 1 FROM dbo.activeflag f WHERE f.activeflagid=" + row + ".activeflagid"
                    + " AND f.enterpriseid=:enterprise AND f.allowaccess=1"
                    + " AND f.effectivefromdate<=statement_timestamp() AND f.effectivetodate>statement_timestamp())";
        return db.createNativeQuery(sql + ")", Boolean.class)
                .setParameter("party", party.getId())
                .setParameter("enterprise", system.getEnterprise().getId())
                .setParameter("credential", credentials[0].toString())
                .getSingleResult()
                .chain(eligible -> {
                    if (!Boolean.TRUE.equals(eligible)) return Uni.createFrom().voidItem();
                    if (!(resource instanceof IWarehouseCoreTable<?, ?, ?, ?> secured))
                        return Uni.createFrom().failure(new SecurityException("Secured session resource required"));
                    return securityTokens
                            .getSecurityToken(db, credentials[0], system, credentials)
                            .chain(token -> {
                                if (token == null || !credentials[0].toString().equals(token.getSecurityToken()))
                                    return Uni.createFrom()
                                            .failure(new SecurityException("Session owner credential unavailable"));
                                return activeFlags
                                        .getActiveFlag(db, system.getEnterprise(), credentials)
                                        .chain(flag -> secured.createSecurityGrant(
                                                db,
                                                system,
                                                system.getEnterprise(),
                                                flag,
                                                token,
                                                false,
                                                true,
                                                false,
                                                true,
                                                credentials))
                                        .invoke(count -> {
                                            if (count == null || count != 1L)
                                                throw new IllegalStateException("Session owner grant was not created");
                                        })
                                        .replaceWithVoid();
                            });
                });
    }

    @Override
    public Uni<IUserSession<?>> expireSession(
            Mutiny.StatelessSession dbSession,
            IInvolvedParty<?, ?> involvedParty,
            IUserSession<?> original,
            ISystems<?, ?> system,
            java.util.UUID... identityToken) {
        if (original == null) {
            return Uni.createFrom().item(original);
        }
        return resourceItemService
                .findByUUID(dbSession, original.getResourceItemID())
                .chain(resourceItem -> {
                    if (resourceItem != null) {
                        // A stateless full-row update can skip the lazy effective-to field.
                        return dbSession.createNativeQuery("""
                                        update resource.resourceitem
                                        set effectivetodate = statement_timestamp()
                                        where resourceitemid = :resourceId and effectivetodate > statement_timestamp()
                                        """)
                                .setParameter("resourceId", resourceItem.getId())
                                .executeUpdate()
                                .chain(ignored -> resourceItem.getDataRow(dbSession).replaceWith(original));
                    }
                    return Uni.createFrom().item(original);
                })
                .onFailure()
                .invoke(error -> log.log(Level.SEVERE, "Error expiring session (stateless)", error));
    }

    @Override
    public Uni<IUserSession<?>> updateSession(
            Mutiny.StatelessSession dbSession,
            IInvolvedParty<?, ?> involvedParty,
            IUserSession<?> session,
            ISystems<?, ?> system,
            java.util.UUID... identityToken) {
        if (system.isFake() || (session == null && involvedParty == null)) {
            return Uni.createFrom().item(session);
        }
        return Uni.createFrom()
                .item(Unchecked.supplier(() -> {
                    try {
                        String sessionString = get(DefaultObjectMapper).writeValueAsString(session);
                        return Strings.isNullOrEmpty(sessionString) ? "{}" : sessionString;
                    } catch (Exception e) {
                        log.log(Level.SEVERE, "Error serializing session", e);
                        throw new RuntimeException(e);
                    }
                }))
                .chain(sessionString -> {
                    return resourceItemService
                            .updateResourceData(
                                    dbSession,
                                    sessionString.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                                    session.getResourceItemID())
                            .replaceWith(session);
                });
    }

    // The outer canonical session map contains strings. PostgreSQL merges this one string at row-update time.
    private static final String ATOMIC_VALUE_UPDATE = """
            UPDATE resource.resourceitemdatavalue v
            SET resourceitemdatavalue = convert_to(jsonb_set(
                convert_from(v.resourceitemdatavalue, 'UTF8')::jsonb,
                ARRAY[cast(:preferenceKey as text)], to_jsonb(cast(:replacement as text)), true)::text, 'UTF8')
            WHERE v.resourceitemdatavalueid = :dataValueId
              AND octet_length(v.resourceitemdatavalue) <= 1048576
              AND jsonb_typeof(convert_from(v.resourceitemdatavalue, 'UTF8')::jsonb) = 'object'
              AND (convert_from(v.resourceitemdatavalue, 'UTF8')::jsonb ->> cast(:preferenceKey as text))
                  IS NOT DISTINCT FROM cast(:expected as text)
            """;

    private Uni<IUserSession<?>> lockedSession(
            Mutiny.StatelessSession db,
            IInvolvedParty<?, ?> party,
            ISystems<?, ?> system,
            String key,
            java.util.UUID... tokens) {
        if (db == null
                || db.currentTransaction() == null
                || party == null
                || party.getId() == null
                || system == null
                || system.isFake()
                || system.getEnterprise() == null
                || system.getEnterprise().getId() == null
                || tokens == null
                || tokens.length == 0
                || java.util.Arrays.stream(tokens).anyMatch(java.util.Objects::isNull)
                || key == null
                || !key.matches("[a-z][a-z0-9._-]{0,149}"))
            return Uni.createFrom().failure(new IllegalArgumentException("Bounded canonical session context required"));
        if (!(party
                instanceof
                com.guicedee.activitymaster.fsdm.client.services.builders.warehouse.base.IWarehouseCoreTable<?, ?, ?, ?>
                        ownerAccess))
            return Uni.createFrom().failure(new SecurityException("Secured session owner required"));
        // Matches NE1's existing realm-appearance writer; also serializes first creation of a SessionObject.
        return db.createNativeQuery("select 1 from pg_advisory_xact_lock(hashtextextended(:key, 0))", Integer.class)
                .setParameter("key", "ne1-session:" + system.getEnterprise().getId() + ":" + party.getId())
                .getSingleResult()
                .chain(() -> ownerAccess.canWrite(db, system, tokens))
                .invoke(allowed -> {
                    if (!Boolean.TRUE.equals(allowed)) throw new SecurityException("Session owner write denied");
                })
                .chain(() -> getUserSession(db, party, system, tokens));
    }

    @Override
    public Uni<String> readSessionValue(
            Mutiny.StatelessSession db,
            IInvolvedParty<?, ?> party,
            ISystems<?, ?> system,
            String key,
            java.util.UUID... tokens) {
        return lockedSession(db, party, system, key, tokens).map(state -> {
            Object value = state.getValues().get(key);
            if (value != null && (!(value instanceof String text) || text.length() > 8192))
                throw new IllegalStateException("Invalid canonical session preference");
            return (String) value;
        });
    }

    @Override
    public Uni<Void> compareAndSetSessionValue(
            Mutiny.StatelessSession db,
            IInvolvedParty<?, ?> party,
            ISystems<?, ?> system,
            String key,
            String expected,
            String replacement,
            java.util.UUID... tokens) {
        if (replacement == null || replacement.length() > 8192 || expected != null && expected.length() > 8192)
            return Uni.createFrom().failure(new IllegalArgumentException("Bounded session preference required"));
        return lockedSession(db, party, system, key, tokens)
                .call(state -> resourceItemService
                        .findByUUID(db, state.getResourceItemID())
                        .chain(resource -> {
                            if (!(resource
                                    instanceof
                                    com.guicedee.activitymaster.fsdm.client.services.builders.warehouse.base
                                                            .IWarehouseCoreTable<
                                                    ?, ?, ?, ?>
                                            access))
                                return Uni.createFrom()
                                        .failure(new SecurityException("Secured session resource required"));
                            return access.canWrite(db, system, tokens).invoke(allowed -> {
                                if (!Boolean.TRUE.equals(allowed))
                                    throw new SecurityException("Session resource write denied");
                            });
                        }))
                .chain(state -> db.createQuery(
                                "SELECT dv.id FROM ResourceItemData rd JOIN rd.dataValue dv WHERE rd.resource.id = :resource",
                                java.util.UUID.class)
                        .setParameter("resource", state.getResourceItemID())
                        .getSingleResultOrNull())
                .onItem()
                .ifNull()
                .failWith(() -> new IllegalStateException("Canonical session data unavailable"))
                .chain(id -> db.createNativeQuery(ATOMIC_VALUE_UPDATE)
                        .setParameter("dataValueId", id)
                        .setParameter("preferenceKey", key)
                        .setParameter("expected", expected)
                        .setParameter("replacement", replacement)
                        .executeUpdate())
                .invoke(rows -> {
                    if (rows != 1) throw new IUserSessionService.ValueConflict();
                })
                .replaceWithVoid();
    }
}
