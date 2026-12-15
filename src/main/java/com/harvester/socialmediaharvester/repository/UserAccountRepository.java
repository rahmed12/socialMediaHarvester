package com.harvester.socialmediaharvester.repository;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import com.harvester.socialmediaharvester.model.UserAccount;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface UserAccountRepository extends ReactiveCrudRepository<UserAccount, Long> {

	@Query("SELECT * FROM user_account WHERE lower(email) = lower(:email)")
	Mono<UserAccount> findByEmailIgnoringCase(String email);

	@Query("SELECT EXISTS (SELECT 1 FROM user_account WHERE lower(email) = lower(:email))")
	Mono<Boolean> existsByEmailIgnoringCase(String email);

	@Query("SELECT EXISTS (SELECT 1 FROM user_account WHERE lower(username) = lower(:username))")
	Mono<Boolean> existsByUsernameIgnoringCase(String username);

	@Query("SELECT EXISTS (SELECT 1 FROM user_account WHERE lower(username) = lower(:username) AND id <> :id)")
	Mono<Boolean> existsByUsernameIgnoringCaseAndIdNot(String username, long id);

	Flux<UserAccount> findAllByOrderByIdAsc();
}
