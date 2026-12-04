package com.harvester.socialmediaharvester.exception;

/**
 * The Platform knows the account, or may, but the app may collect only our own accounts there until the Platform's
 * owner approves a permission and a switch is turned on, such as a Facebook Page we don't own while
 * {@code facebook.public-pages-enabled} is off. It carries what {@code GlobalExceptionHandler} needs to say why in
 * words a person can act on.
 *
 * @param platformName the Platform's display name, such as {@code Facebook}
 * @param accountKind what the Platform calls an account, singular, such as {@code Page}
 * @param switchKey the switch that lets other accounts be collected, such as {@code facebook.public-pages-enabled}
 * @param approver who has to approve first, such as {@code Meta}
 * @param permission what they have to approve, such as {@code Page Public Content Access}
 */
public class AccountNotCollectableException extends RuntimeException {

	private final String platformName;
	private final String accountKind;
	private final String switchKey;
	private final String approver;
	private final String permission;

	public AccountNotCollectableException(String platformName, String accountKind, String switchKey, String approver,
			String permission) {
		super("Only our own " + platformName + " " + accountKind + "s can be collected while " + switchKey
				+ " is off (" + approver + " hasn't approved " + permission + " yet), and this " + accountKind
				+ " isn't one of ours");
		this.platformName = platformName;
		this.accountKind = accountKind;
		this.switchKey = switchKey;
		this.approver = approver;
		this.permission = permission;
	}

	public String platformName() {
		return platformName;
	}

	public String accountKind() {
		return accountKind;
	}

	public String switchKey() {
		return switchKey;
	}

	public String approver() {
		return approver;
	}

	public String permission() {
		return permission;
	}
}
