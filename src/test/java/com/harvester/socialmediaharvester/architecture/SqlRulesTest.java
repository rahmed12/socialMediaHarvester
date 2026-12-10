package com.harvester.socialmediaharvester.architecture;

import java.util.List;
import java.util.stream.Stream;

import net.sourceforge.pmd.lang.rule.Rule;
import net.sourceforge.pmd.test.RuleTst;

/** Runs each SQL rule in the build's PMD ruleset over its samples in {@code xml/<rule>.xml} next to this class. */
class SqlRulesTest extends RuleTst {

	private static final String RULESET = "config/pmd/sql-rules.xml";

	@Override
	protected List<Rule> getRules() {
		return Stream.of("SqlValueConcatenated", "SqlSortConcatenated", "SqlBuiltWithStringBuilder",
				"SqlMustBeConstant")
				.map(rule -> findRule(RULESET, rule))
				.toList();
	}
}
