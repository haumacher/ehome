/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.rules;

import java.util.List;
import java.util.Map;

import junit.framework.Test;
import junit.framework.TestCase;
import junit.framework.TestSuite;

import de.haumacher.ehome.rules.DecisionCells;
import de.haumacher.ehome.rules.RuleText;
import de.haumacher.ehome.rules.RuleText.SyntaxError;

/**
 * {@link DecisionCells}, the cells of a decision table (haumacher/ehome #249): their form, and the
 * condition a cell is on its input, printed as the rule language's canonical text.
 */
@SuppressWarnings("javadoc")
public class TestDecisionCells extends TestCase {

	private static final Map<String, Object> INPUT = Map.of("kind", "datapoint", "name", "x");

	/** The condition of the cell on @x, operands without choices; "" for any. */
	private static String condition(String cell) throws SyntaxError {
		Map<String, Object> node =
			DecisionCells.condition(DecisionCells.parse(cell), INPUT, operand -> DecisionCells.defaultNode(operand, Map.of()));
		return node == null ? "" : RuleText.print(node);
	}

	public void testEmptyIsAny() throws SyntaxError {
		assertTrue(DecisionCells.isAny(null));
		assertTrue(DecisionCells.isAny("  "));
		assertEquals(List.of(), DecisionCells.parse(""));
		assertEquals("", condition(" "));
	}

	public void testValues() throws SyntaxError {
		assertEquals("@x == 3", condition("3"));
		assertEquals("@x == true", condition("true"));
		assertEquals("@x == 21.5", condition(" 21.5 "));
		assertEquals("@x == 06:30", condition("06:30"));
		assertEquals("@x == \"text, with comma\"", condition("\"text, with comma\""));
		assertEquals("@x == $limit", condition("$limit"));
	}

	public void testBareWordIsString() throws SyntaxError {
		assertEquals("@x == \"nacht\"", condition("nacht"));
		assertEquals("@x == \"sonne-vor-fenster\"", condition("sonne-vor-fenster"));
		assertEquals("@x == \"Sonne vor Fenster\"", condition("Sonne vor Fenster"));
		assertEquals("@x == \"bewölkt\"", condition("bewölkt"));
	}

	public void testComparisons() throws SyntaxError {
		assertEquals("@x < 30", condition("< 30"));
		assertEquals("@x >= 70", condition(">=70"));
		assertEquals("@x != 3", condition("!= 3"));
		assertEquals("@x == 5", condition("= 5"));
		assertEquals("@x == 5", condition("== 5"));
		assertEquals("@x <= -2.5", condition("<= -2.5"));
		assertEquals("@x > 20:00", condition("> 20:00"));
	}

	public void testRanges() throws SyntaxError {
		assertEquals("between(@x, 4, 9)", condition("4..9"));
		assertEquals("between(@x, 1.5, 2.5)", condition("1.5 .. 2.5"));
		assertEquals("between(@x, 06:00, 08:30)", condition("06:00..08:30"));
		assertEquals("between(@x, -5, 5)", condition("-5..5"));
	}

	public void testAlternatives() throws SyntaxError {
		assertEquals("between(@x, 1, 3) or between(@x, 10, 12)", condition("1..3, 10..12"));
		assertEquals("@x == 1 or @x == 2 or @x > 7", condition("1, 2, > 7"));
		assertEquals("@x == max(1, 2) or @x == 4", condition("max(1, 2), 4"));
	}

	public void testChoices() throws SyntaxError {
		Map<String, Map<String, Object>> choices = Map.of("nacht", RuleText.literal("integer", Long.valueOf(2)));
		Map<String, Object> node = DecisionCells.condition(DecisionCells.parse("Nacht, 0"), INPUT,
			operand -> DecisionCells.defaultNode(operand, choices));
		assertEquals("@x == 2 or @x == 0", RuleText.print(node));
	}

	public void testValueCells() throws SyntaxError {
		assertEquals("100", DecisionCells.value(" 100 ").text());
		assertEquals("Comfort", DecisionCells.value("Comfort").text());
		assertEquals("$level * 2", DecisionCells.value("$level * 2").text());
		assertTrue(DecisionCells.isWord("sonne-vor-fenster"));
		assertFalse(DecisionCells.isWord("100"));
		assertFalse(DecisionCells.isWord("a  b"));
	}

	public void testSyntaxErrors() {
		assertSyntaxError("<", 1);
		assertSyntaxError("1,,2", 2);
		assertSyntaxError("1..", 3);
		assertSyntaxError("..2", 0);
		assertSyntaxError("1..2..3", 6);
		assertSyntaxError("\"open", 0);
		assertSyntaxError("< 3 +", 5);
		assertSyntaxError("50%", 3);
	}

	private static void assertSyntaxError(String cell, int offset) {
		try {
			DecisionCells.parse(cell);
			fail("No syntax error: " + cell);
		} catch (SyntaxError ex) {
			assertEquals(cell + ": " + ex.getMessage(), offset, ex.getOffset());
		}
	}

	public static Test suite() {
		return new TestSuite(TestDecisionCells.class);
	}

}
