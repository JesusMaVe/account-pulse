package dev.jesusmarentes.accountpulse.query;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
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

	DashboardController(ActivityQueries queries) {
		this.queries = queries;
	}

	@GetMapping("/overview")
	ActivityQueries.Overview overview() {
		return queries.overview();
	}

	@GetMapping("/trends")
	List<ActivityQueries.DayActivity> trends(@RequestParam LocalDate from, @RequestParam LocalDate to,
			@RequestParam(required = false) String event, @RequestParam(required = false) String account) {
		if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The range must have 1 to " + MAX_DAYS + " days");
		}
		return queries.trends(from, to, blankToNull(event), blankToNull(account));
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

	/** Such as a NUL character in a search, or a date that PostgreSQL cannot represent. */
	@ExceptionHandler(DataIntegrityViolationException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	void refusedByTheDatabase() {
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value;
	}
}
