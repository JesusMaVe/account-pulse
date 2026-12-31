package dev.jesusmarentes.accountpulse.query;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("api")
@RequestMapping("/api")
class DashboardController {

	private static final int MAX_DAYS = 400;
	private final ActivityQueries queries;
	private final FunnelQueries funnels;
	private final RetentionQueries retention;

	DashboardController(ActivityQueries queries, FunnelQueries funnels, RetentionQueries retention) {
		this.queries = queries;
		this.funnels = funnels;
		this.retention = retention;
	}

	@GetMapping("/overview")
	ActivityQueries.Overview overview() {
		return queries.overview();
	}

	@GetMapping("/trends")
	List<ActivityQueries.DayActivity> trends(@RequestParam LocalDate from, @RequestParam LocalDate to,
			@RequestParam(required = false) String event, @RequestParam(required = false) String account) {
		checkRange(from, to);
		return queries.trends(from, to, blankToNull(event), blankToNull(account));
	}

	@GetMapping("/funnel")
	List<FunnelQueries.Step> funnel(@RequestParam List<String> step, @RequestParam LocalDate from,
			@RequestParam LocalDate to, @RequestParam(defaultValue = "7") int window,
			@RequestParam(defaultValue = "account") String by) {
		checkRange(from, to);
		if (step.size() < 2 || step.size() > 8 || window < 1 || window > 90 || !Set.of("account", "user").contains(by)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"A funnel has 2 to 8 steps, a window of 1 to 90 days, and counts by account or user");
		}
		return funnels.funnel(step, from, to, window,
				by.equals("user") ? FunnelQueries.Unit.USER : FunnelQueries.Unit.ACCOUNT);
	}

	@GetMapping("/retention")
	List<RetentionQueries.Cohort> retention(@RequestParam(defaultValue = "12") int weeks) {
		if (weeks < 1 || weeks > 52) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "weeks goes from 1 to 52");
		}
		return retention.retention(weeks);
	}

	@GetMapping("/accounts")
	ActivityQueries.AccountPage accounts(@RequestParam(defaultValue = "false") boolean declining,
			@RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "change") String sort,
			@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
		if (page < 1 || size < 1 || size > 100) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page starts at 1 and size goes from 1 to 100");
		}
		if (!ActivityQueries.SORTS.containsKey(sort.startsWith("-") ? sort.substring(1) : sort)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown sort");
		}
		return queries.accounts(declining, search.strip(), sort, page, size);
	}

	/** The ID goes in the query string because it can contain slashes. */
	@GetMapping("/account")
	ActivityQueries.AccountDetails account(@RequestParam String id) {
		return queries.account(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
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
