package com.harvester.socialmediaharvester.exception;

/** No Data Deletion Request was answered with this confirmation code. */
public class DataDeletionRequestNotFoundException extends RuntimeException {

	public DataDeletionRequestNotFoundException() {
		super("Data Deletion Request not found");
	}
}
