package com.harvester.buildtools.changedlines.fixture;

import java.util.List;
import java.util.function.IntSupplier;

/** Code for PIT to mutate in the filter's tests; each test lists lines by the marker comment at their end. */
public class Mutable {

	public int outer(int value) {
		return value + 1; // outer
	}

	public int otherOuter(int value) {
		return value - 1; // other outer
	}

	public List<Integer> doubled(List<Integer> values) {
		return values.stream().map(value -> value * 2).toList(); // lambda
	}

	public IntSupplier anonymous(int value) {
		return new IntSupplier() {
			@Override
			public int getAsInt() {
				return value + 3; // anonymous
			}
		};
	}

	public static class Nested {

		public int nested(int value) {
			return value + 4; // nested
		}
	}
}

class SecondTopLevel {

	int second(int value) {
		return value + 5; // second top-level
	}
}
