package com.harvester.socialmediaharvester.exception;

/** A Collection Schedule that can't be saved, and why; {@code GlobalExceptionHandler} words the reason. */
public class InvalidScheduleException extends RuntimeException {

	/** What is wrong with the schedule entered. */
	public enum Reason {
		NO_TIMES,
		NO_DAY_RULE,
		NO_WEEKDAYS,
		MONTH_DAYS_OUT_OF_RANGE,
		EVERY_N_DAYS_OUT_OF_RANGE,
		NO_START_DATE,
		NEVER_RUNS
	}

	private final Reason reason;

	public InvalidScheduleException(Reason reason) {
		super("Invalid Collection Schedule: " + reason);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
