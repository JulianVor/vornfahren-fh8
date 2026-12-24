package de.vornfahren.account;

import de.vornfahren.common.web.ForbiddenException;
import de.vornfahren.common.web.UnauthorizedException;
import de.vornfahren.gov.GovBulkService;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;

/**
 * Prueft unmittelbar vor jedem Aufruf eines Endpunkts die fertig eingelesenen Werte: Jede darin vorkommende Kennung muss
 * zu einem Stammbaum gehoeren, zu dem das Konto Zugang hat. Ohne weitere Angabe darf ein Mitglied lesen und nur der
 * Besitzer aendern. Ein neuer Endpunkt ist damit geschuetzt, ohne selbst etwas tun zu muessen.
 */
@Component
public class AccessCheck {

    private static final String OWN_PACKAGE = "de.vornfahren.";

    private final Access access;
    private final LocalAccess local;
    private final ObjectProvider<GovBulkService> bulkJobs;

    public AccessCheck(Access access, LocalAccess local, ObjectProvider<GovBulkService> bulkJobs) {
        this.access = access;
        this.local = local;
        this.bulkJobs = bulkJobs;
    }

    public void verify(HandlerMethod method, Object[] args) {
        if (!method.getBeanType().getName().startsWith(OWN_PACKAGE)) {
            return;
        }
        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        if (has(method, LocalOnly.class) && !local.isLocal(request)) {
            throw new ForbiddenException("Das geht nur auf dem Rechner, auf dem Vornfahren läuft.");
        }
        if (has(method, SelfScoped.class)) {
            return;
        }
        Set<UUID> ids = new LinkedHashSet<>();
        var parameters = method.getMethodParameters();
        for (int i = 0; i < args.length; i++) {
            if (!parameters[i].hasParameterAnnotation(Unscoped.class)) {
                collect(args[i], ids, new HashSet<>());
            }
        }
        boolean write = !"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod());
        if (ids.isEmpty()) {
            if (write) {
                throw new ForbiddenException("Diese Aktion ist nicht erlaubt.");
            }
            return;
        }
        UUID account = access.currentAccountId();
        if (account == null) {
            throw new UnauthorizedException("Bitte anmelden.");
        }
        Map<UUID, UUID> trees = access.treesOf(ids);
        Map<UUID, Role> roles = access.memberships(account);
        boolean ownerNeeded = has(method, OwnerOnly.class) || (write && !has(method, MemberAllowed.class));
        boolean owner = true;
        for (UUID id : ids) {
            UUID tree = trees.containsKey(id) ? trees.get(id) : treeOfJob(id).orElse(null);
            Role role = tree == null ? null : roles.get(tree);
            if (role == null) {
                throw Access.unknown(id);
            }
            owner &= role == Role.OWNER;
        }
        if (ownerNeeded && !owner) {
            throw new ForbiddenException("Das darf nur, wem der Stammbaum gehört.");
        }
    }

    private Optional<UUID> treeOfJob(UUID id) {
        GovBulkService jobs = bulkJobs.getIfAvailable();
        return jobs == null ? Optional.empty() : jobs.treeOf(id);
    }

    private static boolean has(HandlerMethod method, Class<? extends Annotation> type) {
        return method.hasMethodAnnotation(type) || AnnotatedElementUtils.hasAnnotation(method.getBeanType(), type);
    }

    /** Alle Kennungen in einem Wert: direkt, in Listen und in den Feldern eigener Datenklassen. */
    private static void collect(Object value, Set<UUID> into, Set<Object> seen) {
        if (value instanceof UUID id) {
            into.add(id);
        } else if (value instanceof Optional<?> optional) {
            optional.ifPresent(v -> collect(v, into, seen));
        } else if (value instanceof Iterable<?> many) {
            many.forEach(v -> collect(v, into, seen));
        } else if (value instanceof Object[] many) {
            for (Object v : many) {
                collect(v, into, seen);
            }
        } else if (value instanceof Map<?, ?> map) {
            map.forEach((k, v) -> {
                collect(k, into, seen);
                collect(v, into, seen);
            });
        } else if (value != null && !(value instanceof Enum<?>) && value.getClass().getName().startsWith(OWN_PACKAGE)
                && seen.add(value)) {
            fields(value, into, seen);
        }
    }

    private static void fields(Object value, Set<UUID> into, Set<Object> seen) {
        try {
            if (value.getClass().isRecord()) {
                for (RecordComponent component : value.getClass().getRecordComponents()) {
                    var accessor = component.getAccessor();
                    accessor.setAccessible(true);
                    collect(accessor.invoke(value), into, seen);
                }
                return;
            }
            for (Class<?> type = value.getClass(); type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers())) {
                        field.setAccessible(true);
                        collect(field.get(value), into, seen);
                    }
                }
            }
        } catch (IllegalAccessException | InvocationTargetException e) {
            // Was sich nicht pruefen laesst, wird nicht durchgelassen
            throw new IllegalStateException(e);
        }
    }
}
