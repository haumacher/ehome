/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.knx;

import java.util.regex.PatternSyntaxException;

import junit.framework.Test;
import junit.framework.TestCase;
import junit.framework.TestSuite;

import de.haumacher.ehome.knx.EtsRegex;

/**
 * The patterns of text parameters read as ETS reads them ({@link EtsRegex}, haumacher/ehome #235): a .NET regular
 * expression a value must contain a match of, translated into Java.
 */
@SuppressWarnings("javadoc")
public class TestEtsRegex extends TestCase {

	/** The pattern of MDT's and Theben's DALI gateways for "must not be empty": a search, not a whole match. */
	public void testSearch() {
		assertFalse(EtsRegex.matches(".", ""));
		assertTrue(EtsRegex.matches(".", "x"));
		assertTrue(EtsRegex.matches(".", "dali1234"));
		assertTrue(EtsRegex.matches("[0-9]", "abc5"));
	}

	/** Anchored only where the pattern says so. */
	public void testAnchors() {
		String pattern = "^([A-Za-z0-9]{3,20})$";
		assertTrue(EtsRegex.matches(pattern, "user1"));
		assertFalse(EtsRegex.matches(pattern, "us"));
		assertFalse(EtsRegex.matches(pattern, "user 1"));
		assertFalse(EtsRegex.matches(pattern, "123456789012345678901"));
		assertTrue(EtsRegex.matches("^[A-Z0-9]{6}$", "ABC123"));
		assertFalse(EtsRegex.matches("^[A-Z0-9]{6}$", "ABC1234"));
		assertFalse(EtsRegex.matches("^[A-Z0-9]{6}$", "abc123"));
		// As in .NET, $ also matches before a final line feed; only a line feed ends a line.
		assertTrue(EtsRegex.matches("^[A-Z0-9]{6}$", "ABC123\n"));
		assertFalse(EtsRegex.matches("^[A-Z0-9]{6}$", "ABC123\r"));
		assertTrue(EtsRegex.matches("^.$", "\r"));
		assertFalse(EtsRegex.matches("^.$", "\n"));
	}

	/** The inline comment of .NET, which MDT's colors carry, is no part of the match; Java does not know it. */
	public void testComment() {
		String pattern = "^#[0-9a-fA-F]{6}$(?# TypeColor:RGB)";
		assertEquals("^#[0-9a-fA-F]{6}$", EtsRegex.toJava(pattern));
		assertTrue(EtsRegex.matches(pattern, "#FF8800"));
		assertTrue(EtsRegex.matches(pattern, "#00ff00"));
		assertFalse(EtsRegex.matches(pattern, "#00ff0g"));
		assertFalse(EtsRegex.matches(pattern, "FF8800"));
		assertFalse(EtsRegex.matches(pattern, "# TypeColor:RGB"));
		assertEquals("a(b)c", EtsRegex.toJava("a(?#x)(b)(?# y [ z)c"));
		// Within a class, "(?#" is no comment.
		assertEquals("[(?#]x", EtsRegex.toJava("[(?#]x"));
		// An escaped parenthesis opens no comment.
		assertEquals("\\(?#x", EtsRegex.toJava("\\(?#x"));
		assertError("a(?# open");
	}

	/** No pattern, an empty one: every value. */
	public void testEmpty() {
		assertTrue(EtsRegex.matches(null, ""));
		assertTrue(EtsRegex.matches("", ""));
		assertTrue(EtsRegex.matches("", "anything"));
	}

	/** Within a class, .NET reads "[" and "&&" literally, Java as a nested class and an intersection. */
	public void testCharacterClasses() {
		assertEquals("[a\\[b]", EtsRegex.toJava("[a[b]"));
		assertTrue(EtsRegex.matches("^[a[b]$", "["));
		assertFalse(EtsRegex.matches("^[a[b]$", "]"));
		assertTrue(EtsRegex.matches("^[a&&b]$", "&"));
		assertTrue(EtsRegex.matches("^[a&&b]$", "a"));
		// A bracket first in the class is literal.
		assertTrue(EtsRegex.matches("^[]a]$", "]"));
		assertTrue(EtsRegex.matches("^[^]a]$", "b"));
		assertFalse(EtsRegex.matches("^[^]a]$", "]"));
		// Escapes stay as they are.
		assertTrue(EtsRegex.matches("^[\\]x]+$", "]x]"));
		assertTrue(EtsRegex.matches("^\\[\\d\\]$", "[7]"));
	}

	/** The subtraction of .NET becomes the intersection with the complement. */
	public void testSubtraction() {
		assertEquals("[a-z&&[^aeiou]]", EtsRegex.toJava("[a-z-[aeiou]]"));
		assertTrue(EtsRegex.matches("^[a-z-[aeiou]]+$", "xyz"));
		assertFalse(EtsRegex.matches("^[a-z-[aeiou]]+$", "xaz"));
		assertEquals("[a-z&&[aeiou]]", EtsRegex.toJava("[a-z-[^aeiou]]"));
		assertTrue(EtsRegex.matches("^[a-z-[^aeiou]]+$", "aei"));
		assertFalse(EtsRegex.matches("^[a-z-[^aeiou]]+$", "x"));
		// An escaped hyphen before a bracket is no subtraction.
		assertEquals("[+\\-\\[]", EtsRegex.toJava("[+\\-[]"));
		assertTrue(EtsRegex.matches("^[+\\-[]$", "["));
	}

	/** The classes of .NET are those of Unicode. */
	public void testUnicode() {
		assertTrue(EtsRegex.matches("^\\w+$", "Küche"));
		assertTrue(EtsRegex.matches("^\\d$", "٣"));
		assertTrue(EtsRegex.matches("^(?i)küche$", "KÜCHE"));
	}

	/** A pattern that is no regular expression, or uses a construct of .NET without a counterpart, is refused. */
	public void testInvalid() {
		assertError("[a-z");
		assertError("(a");
		assertError("(?'name'a)");
		assertError("(?<a-b>x)");
	}

	private static void assertError(String pattern) {
		try {
			EtsRegex.compile(pattern);
			fail("Compiled: " + pattern);
		} catch (PatternSyntaxException ex) {
			// Expected.
		}
	}

	public static Test suite() {
		return new TestSuite(TestEtsRegex.class);
	}

}
