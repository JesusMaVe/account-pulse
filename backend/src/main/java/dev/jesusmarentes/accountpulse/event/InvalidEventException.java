package dev.jesusmarentes.accountpulse.event;

/** The message can never become a valid Event, so retrying it is pointless. */
public class InvalidEventException extends RuntimeException {

	private final String code;

	public InvalidEventException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}
}
