package com.harvester.socialmediaharvester.exception;

/** The account is already a Handle, under this Brand; a Handle belongs to one Brand only. */
public class HandleAlreadyTrackedException extends RuntimeException {

	private final String brandName;

	public HandleAlreadyTrackedException(String brandName) {
		super("Handle already tracked");
		this.brandName = brandName;
	}

	public String brandName() {
		return brandName;
	}
}
