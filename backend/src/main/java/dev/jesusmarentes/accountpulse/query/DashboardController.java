package dev.jesusmarentes.accountpulse.query;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("api")
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
class DashboardController {

	private static final int MAX_DAYS = 400;
	private static final String WORKSPACE = "workspaceId";
	private final ActivityQueries queries;
	private final FunnelQueries funnels;
	private final RetentionQueries retention;
	private final DashboardWorkspace workspaces;
	private final QueryCache cache;

	DashboardController(ActivityQueries queries, FunnelQueries funnels, RetentionQueries retention,
			DashboardWorkspace workspaces, QueryCache cache) {
		this.queries = queries;
		this.funnels = funnels;
		this.retention = retention;
		this.workspaces = workspaces;
		this.cache = cache;
	}

	/** Runs before every method below. Not found, rather than forbidden, so nobody learns which ones exist. */
	@ModelAttribute(WORKSPACE)
	UUID workspace(Authentication member, @RequestParam(name = "workspace", required = false) String slug) {
		return workspaces.find(member.getName(), blankToNull(slug))
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}

	@GetMapping("/overview")
	String overview(@ModelAttribute(name = WORKSPACE, binding = false) UUID workspace) {
		return cached(workspace, "overview", () -> queries.overview(workspace));
	}

	@GetMapping("/trends")
	String trends(@ModelAttribute(name = WORKSPACE, binding = false) UUID workspace, @RequestParam LocalDate from, @RequestParam LocalDate to,
			@RequestParam(required = false) String event, @RequestParam(required = false) String account) {
		checkRange(from, to);
		return cached(workspace, "trends", () -> queries.trends(workspace, from, to, blankToNull(event), blankToNull(account)), from, to, event,
				account);
	}

	@GetMapping("/funnel")
	String funnel(@ModelAttribute(name = WORKSPACE, binding = false) UUID workspace, @RequestParam List<String> step, @RequestParam LocalDate from,
			@RequestParam LocalDate to, @RequestParam(defaultValue = "7") int window,
			@RequestParam(defaultValue = "account") String by) {
		checkRange(from, to);
		if (step.size() < 2 || step.size() > 8 || window < 1 || window > 90 || !Set.of("account", "user").contains(by)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"A funnel has 2 to 8 steps, a window of 1 to 90 days, and counts by account or user");
		}
		return cached(workspace, "funnel", () -> funnels.funnel(workspace, step, from, to, window,
				by.equals("user") ? FunnelQueries.Unit.USER : FunnelQueries.Unit.ACCOUNT), step, from, to, window, by);
	}

	@GetMapping("/retention")
	String retention(@ModelAttribute(name = WORKSPACE, binding = false) UUID workspace, @RequestParam(defaultValue = "12") int weeks) {
		if (weeks < 1 || weeks > 52) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "weeks goes from 1 to 52");
		}
		return cached(workspace, "retention", () -> retention.retention(workspace, weeks), weeks);
	}

	@GetMapping("/accounts")
	String accounts(@ModelAttribute(name = WORKSPACE, binding = false) UUID workspace, @RequestParam(defaultValue = "false") boolean declining,
			@RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "change") String sort,
			@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
		if (page < 1 || size < 1 || size > 100) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page starts at 1 and size goes from 1 to 100");
		}
		if (!ActivityQueries.SORTS.containsKey(sort.startsWith("-") ? sort.substring(1) : sort)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown sort");
		}
		return cached(workspace, "accounts", () -> queries.accounts(workspace, declining, search.strip(), sort, page, size), declining,
				search.strip(), sort, page, size);
	}

	/** The ID goes in the query string because it can contain slashes. */
	@GetMapping("/account")
	String account(@ModelAttribute(name = WORKSPACE, binding = false) UUID workspace, @RequestParam String id) {
		return cached(workspace, "account",
				() -> queries.account(workspace, id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)), id);
	}

	/** The date is part of the key because "the latest 28 days" changes at midnight. */
	private String cached(UUID workspace, String query, Supplier<?> answer, Object... parameters) {
		return cache.get(workspace, query, new Object[] { queries.today(), parameters }, answer);
	}

	private static void checkRange(LocalDate from, LocalDate to) {
		if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The range must have 1 to " + MAX_DAYS + " days");
		}
	}

	/** Such as a NUL character in a search, or a date that PostgreSQL cannot represent. */
	@ExceptionHandler(DataIntegrityViolationException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	void refusedByTheDatabase() {
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value;
	}
}
