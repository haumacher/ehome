/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.knx;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * A regular expression of a KNX product file (the pattern of a text parameter, <code>TypeText@Pattern</code>,
 * haumacher/ehome #235) read as ETS reads it, translated into a Java {@link Pattern}.
 *
 * <p>
 * ETS is a .NET application and checks a value with <code>Regex.IsMatch</code>: the value must contain a
 * match, the pattern is anchored only where it says so (<code>^</code>, <code>$</code>). The product files
 * show it: MDT and Theben give a text type of 8 or 16 characters the pattern <code>.</code> with the message
 * "Password must not be empty!", and write <code>^[A-Z0-9]{6}$</code> where the whole value is meant. They
 * also use the inline comment of .NET (<code>^#[0-9a-fA-F]{6}$(?# TypeColor:RGB)</code>), which Java does
 * not know. So a value matches if {@link java.util.regex.Matcher#find()} finds the translated pattern in it
 * (not an implicitly anchored XML Schema pattern).
 * </p>
 *
 * <p>
 * The translation covers where the two dialects differ in constructs a pattern of a product file may use:
 * an inline comment <code>(?#...)</code> is removed; within a character class, <code>[</code> and
 * <code>&amp;</code> are literal in .NET and are escaped (Java reads them as a nested class and an
 * intersection), a <code>]</code> directly after the opening bracket (and its <code>^</code>) is literal in
 * both and is escaped, and a subtraction <code>[a-z-[aeiou]]</code> becomes the intersection with the
 * complement <code>[a-z&amp;&amp;[^aeiou]]</code>. The classes <code>\d</code>, <code>\w</code>,
 * <code>\s</code> and <code>\b</code> are those of Unicode as in .NET
 * ({@link Pattern#UNICODE_CHARACTER_CLASS}), and only <code>\n</code> ends a line (<code>.</code> and
 * <code>$</code> as in .NET, {@link Pattern#UNIX_LINES}). Constructs of .NET without a counterpart in Java
 * (balancing groups, a group name in apostrophes, named blocks <code>\p{IsGreek}</code>) are not translated:
 * the pattern does not compile, and {@link #compile(String)} says why.
 * </p>
 */
public final class EtsRegex {

	private static final int FLAGS = Pattern.UNICODE_CHARACTER_CLASS | Pattern.UNIX_LINES;

	/** The compiled patterns (a {@link Pattern} or the {@link PatternSyntaxException}) by their ETS text. */
	private static final Map<String, Object> COMPILED = new ConcurrentHashMap<>();

	private EtsRegex() {
		// Static helpers.
	}

	/**
	 * The given pattern of a product file as a Java pattern (cached), to be searched for in a value with
	 * {@link java.util.regex.Matcher#find()} (see {@link #matches(String, String)}).
	 *
	 * @throws PatternSyntaxException
	 *         If the pattern is no regular expression, or uses a construct of .NET without a counterpart in
	 *         Java.
	 */
	public static Pattern compile(String pattern) throws PatternSyntaxException {
		Object compiled = COMPILED.computeIfAbsent(pattern, EtsRegex::compileUncached);
		if (compiled instanceof PatternSyntaxException ex) {
			throw ex;
		}
		return (Pattern) compiled;
	}

	private static Object compileUncached(String pattern) {
		try {
			return Pattern.compile(toJava(pattern), FLAGS);
		} catch (PatternSyntaxException ex) {
			return ex;
		}
	}

	/**
	 * Whether the given value matches the given pattern of a product file as ETS checks it: the value
	 * contains a match. An empty pattern or none admits every value.
	 *
	 * @throws PatternSyntaxException
	 *         See {@link #compile(String)}.
	 */
	public static boolean matches(String pattern, String value) throws PatternSyntaxException {
		if (pattern == null || pattern.isEmpty()) {
			return true;
		}
		return compile(pattern).matcher(value == null ? "" : value).find();
	}

	/**
	 * The given .NET regular expression in the syntax of {@link Pattern}, see the class comment.
	 *
	 * @throws PatternSyntaxException
	 *         If an inline comment or a subtraction of a character class is not closed.
	 */
	public static String toJava(String pattern) throws PatternSyntaxException {
		StringBuilder out = new StringBuilder(pattern.length() + 8);
		int length = pattern.length();
		int n = 0;
		while (n < length) {
			char c = pattern.charAt(n);
			if (c == '\\') {
				n = escape(pattern, n, out);
			} else if (c == '(' && pattern.startsWith("(?#", n)) {
				int end = pattern.indexOf(')', n + 3);
				if (end < 0) {
					throw new PatternSyntaxException("Unclosed comment", pattern, n);
				}
				n = end + 1;
			} else if (c == '[') {
				n = characterClass(pattern, n, out, false);
			} else {
				out.append(c);
				n++;
			}
		}
		return out.toString();
	}

	/**
	 * Copies the character class starting at the given position (its <code>[</code>) and returns the position
	 * after its <code>]</code>.
	 *
	 * @param complement
	 *        Whether the class is subtracted from the enclosing one: it is written as its complement.
	 */
	private static int characterClass(String pattern, int start, StringBuilder out, boolean complement) {
		int length = pattern.length();
		int n = start + 1;
		boolean negated = n < length && pattern.charAt(n) == '^';
		if (negated) {
			n++;
		}
		out.append(negated != complement ? "[^" : "[");
		if (n < length && pattern.charAt(n) == ']') {
			// A bracket first in the class is literal.
			out.append("\\]");
			n++;
		}
		while (n < length) {
			char c = pattern.charAt(n);
			if (c == '\\') {
				n = escape(pattern, n, out);
			} else if (c == ']') {
				out.append(']');
				return n + 1;
			} else if (c == '-' && n + 1 < length && pattern.charAt(n + 1) == '[') {
				// .NET subtraction: the subtracted class is the last part of the class.
				out.append("&&");
				n = characterClass(pattern, n + 1, out, true);
			} else if (c == '[' || c == '&') {
				out.append('\\').append(c);
				n++;
			} else {
				out.append(c);
				n++;
			}
		}
		throw new PatternSyntaxException("Unclosed character class", pattern, start);
	}

	/**
	 * Copies the escape sequence at the given position (its backslash) and returns the position after it.
	 */
	private static int escape(String pattern, int n, StringBuilder out) {
		out.append('\\');
		if (n + 1 < pattern.length()) {
			out.append(pattern.charAt(n + 1));
			return n + 2;
		}
		return n + 1;
	}

}
