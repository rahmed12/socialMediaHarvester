package com.harvester.socialmediaharvester.exception;

/** No Post has this id, or only one whose Handle is removed. */
public class PostNotFoundException extends RuntimeException {

	public PostNotFoundException() {
		super("Post not found");
	}
}
