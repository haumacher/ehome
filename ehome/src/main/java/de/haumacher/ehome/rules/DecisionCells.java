/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.haumacher.ehome.rules.RuleText.SyntaxError;

/**
 * The cells of a decision table (haumacher/ehome #249), written as one reads them: a condition cell
 * tests the value of its input, a value cell is the value of an output.
 *
 * <p>
 * A condition cell is empty (any value), or alternatives separated by commas, any of which holds:
 * </p>
 * <ul>
 * <li>an operand: the input equals it (<code>nacht</code>, <code>true</code>, <code>3</code>);</li>
 * <li>a comparison, an operator followed by an operand: <code>&lt; 30</code>, <code>&gt;= 70</code>,
 * <code>!= 3</code>, <code>= 5</code> (also <code>==</code>);</li>
 * <li>a range, two operands joined by <code>..</code>: the input lies between them, both included
 * (<code>4..9</code>).</li>
 * </ul>
 *
 * <p>
 * An operand is the name of a choice of the input, an expression of the rule language (a literal
 * <code>21.5</code>, <code>06:30</code>, <code>"text"</code>, a reference <code>$limit</code>), or a
 * bare word that is neither (a letter first, then letters, digits, <code>_ - .</code> and inner
 * spaces), which is a string. What an operand is beyond its form (the choices of the input) the caller
 * decides ({@link Resolver}); this class knows the form alone. A comma, <code>..</code> or an
 * operator inside a string literal or parentheses belongs to the operand.
 * </p>
 */
public final class DecisionCells {

	/** The test of an alternative of a condition cell. */
	public sealed interface Test permits Compare, Range {
		// Either.
	}

	/**
	 * The input compared with an operand.
	 *
	 * @param op
	 *        The operator of the rule language: <code>== != &lt; &lt;= &gt; &gt;=</code>.
	 * @param operand
	 *        The operand.
	 */
	public record Compare(String op, Operand operand) implements Test {
		// A record.
	}

	/**
	 * The input between two operands, both included.
	 */
	public record Range(Operand low, Operand high) implements Test {
		// A record.
	}

	/**
	 * An operand as written.
	 *
	 * @param text
	 *        The text, trimmed.
	 * @param offset
	 *        The position of the text in the cell (0-based).
	 */
	public record Operand(String text, int offset) {
		// A record.
	}

	/**
	 * What an operand stands for: the node of the rule language's AST.
	 */
	public interface Resolver {

		/**
		 * The node of the operand.
		 *
		 * @throws SyntaxError
		 *         If the operand stands for nothing (a bare word that is no choice of an input with
		 *         choices).
		 */
		Map<String, Object> resolve(Operand operand) throws SyntaxError;
	}

	private static final String[] OPERATORS = { "<=", ">=", "!=", "==", "<", ">", "=" };

	private DecisionCells() {
		// Static only.
	}

	/**
	 * Whether the cell text is empty: any value.
	 */
	public static boolean isAny(String cell) {
		return cell == null || cell.isBlank();
	}

	/**
	 * The alternatives of a condition cell; empty for an empty cell (any value).
	 *
	 * @throws SyntaxError
	 *         If the text is no condition: an empty alternative, an operator or a range without an
	 *         operand, an operand that is neither an expression nor a bare word.
	 */
	public static List<Test> parse(String cell) throws SyntaxError {
		List<Test> result = new ArrayList<>();
		if (isAny(cell)) {
			return result;
		}
		for (int[] part : split(cell, ",")) {
			result.add(test(cell, part[0], part[1]));
		}
		return result;
	}

	private static Test test(String cell, int start, int end) throws SyntaxError {
		int[] trimmed = trim(cell, start, end);
		if (trimmed[0] >= trimmed[1]) {
			throw new SyntaxError("an empty alternative", start);
		}
		String text = cell.substring(trimmed[0], trimmed[1]);
		for (String op : OPERATORS) {
			if (text.startsWith(op)) {
				Operand operand = operand(cell, trimmed[0] + op.length(), trimmed[1]);
				return new Compare(op.equals("=") ? "==" : op, operand);
			}
		}
		List<int[]> sides = split(cell.substring(0, trimmed[1]), "..", trimmed[0]);
		if (sides.size() == 2) {
			return new Range(operand(cell, sides.get(0)[0], sides.get(0)[1]), operand(cell, sides.get(1)[0], sides.get(1)[1]));
		}
		if (sides.size() > 2) {
			throw new SyntaxError("a range has two ends", sides.get(2)[0]);
		}
		return new Compare("==", operand(cell, trimmed[0], trimmed[1]));
	}

	/**
	 * The operand of a value cell or of the value of an input while it is unknown: the whole text,
	 * one operand.
	 *
	 * @throws SyntaxError
	 *         If the text is neither an expression nor a bare word.
	 */
	public static Operand value(String text) throws SyntaxError {
		return operand(text, 0, text.length());
	}

	private static Operand operand(String cell, int start, int end) throws SyntaxError {
		int[] trimmed = trim(cell, start, end);
		if (trimmed[0] >= trimmed[1]) {
			throw new SyntaxError("a value expected", Math.min(start, cell.length()));
		}
		String text = cell.substring(trimmed[0], trimmed[1]);
		if (!isWord(text)) {
			try {
				RuleText.parse(text);
			} catch (SyntaxError ex) {
				throw new SyntaxError(ex.getMessage(), trimmed[0] + ex.getOffset());
			}
		}
		return new Operand(text, trimmed[0]);
	}

	/**
	 * Whether the text is a bare word: a letter first, then letters, digits, <code>_ - .</code> and
	 * single inner spaces. The keywords of the rule language (<code>true</code>, <code>and</code>, ...)
	 * are words too; the {@link #defaultNode(Operand, Map)} reads <code>true</code> and
	 * <code>false</code> as the literals.
	 */
	public static boolean isWord(String text) {
		if (text.isEmpty() || !Character.isLetter(text.charAt(0)) || text.endsWith(" ")) {
			return false;
		}
		for (int i = 1; i < text.length(); i++) {
			char c = text.charAt(i);
			boolean allowed = Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.'
				|| (c == ' ' && text.charAt(i - 1) != ' ');
			if (!allowed) {
				return false;
			}
		}
		return true;
	}

	/**
	 * The node of an operand without choices: the expression it is, else (a bare word) a string
	 * literal; a choice of the given ones (by name, ignoring case) first.
	 *
	 * @param choices
	 *        The choices of the input by their names (lower case), each with its node; empty for an
	 *        input without choices.
	 */
	public static Map<String, Object> defaultNode(Operand operand, Map<String, Map<String, Object>> choices) {
		Map<String, Object> choice = choices.get(operand.text().toLowerCase(java.util.Locale.ROOT));
		if (choice != null) {
			return choice;
		}
		try {
			return RuleText.parse(operand.text());
		} catch (SyntaxError ex) {
			return RuleText.literal("string", operand.text());
		}
	}

	/**
	 * The condition of a cell on the given input, an expression of type boolean:
	 * <code>input == a or input &lt; b or between(input, c, d)</code>; <code>null</code> for an empty
	 * cell (any value).
	 *
	 * @param tests
	 *        The alternatives of the cell ({@link #parse(String)}).
	 * @param input
	 *        The input's expression; each alternative gets a copy of it.
	 * @param resolver
	 *        What the operands stand for.
	 */
	public static Map<String, Object> condition(List<Test> tests, Map<String, Object> input, Resolver resolver)
			throws SyntaxError {
		Map<String, Object> result = null;
		for (Test test : tests) {
			Map<String, Object> node;
			if (test instanceof Compare compare) {
				node = binary(compare.op(), copy(input), resolver.resolve(compare.operand()));
			} else {
				Range range = (Range) test;
				node = new LinkedHashMap<>();
				node.put("kind", "call");
				node.put("function", "between");
				node.put("args", List.of(copy(input), resolver.resolve(range.low()), resolver.resolve(range.high())));
			}
			result = result == null ? node : binary("or", result, node);
		}
		return result;
	}

	/**
	 * A binary node of the AST.
	 */
	public static Map<String, Object> binary(String op, Map<String, Object> left, Map<String, Object> right) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("kind", "binary");
		result.put("op", op);
		result.put("left", left);
		result.put("right", right);
		return result;
	}

	/**
	 * A deep copy of an AST node.
	 */
	@SuppressWarnings("unchecked")
	public static <T> T copy(T node) {
		if (node instanceof Map<?, ?> map) {
			Map<String, Object> result = new LinkedHashMap<>();
			map.forEach((key, value) -> result.put((String) key, copy(value)));
			return (T) result;
		}
		if (node instanceof List<?> list) {
			List<Object> result = new ArrayList<>();
			for (Object item : list) {
				result.add(copy(item));
			}
			return (T) result;
		}
		return node;
	}

	// ---- splitting ---------------------------------------------------------------------------

	private static List<int[]> split(String text, String separator) throws SyntaxError {
		return split(text, separator, 0);
	}

	/**
	 * The parts of the text from the given start, separated by the separator outside string literals
	 * and parentheses, as start and end offsets.
	 */
	private static List<int[]> split(String text, String separator, int from) throws SyntaxError {
		List<int[]> result = new ArrayList<>();
		int depth = 0;
		int start = from;
		int i = from;
		while (i < text.length()) {
			char c = text.charAt(i);
			if (c == '"') {
				i = endOfString(text, i);
				continue;
			}
			if (c == '(') {
				depth++;
			} else if (c == ')') {
				depth--;
			} else if (depth == 0 && text.startsWith(separator, i)) {
				result.add(new int[] { start, i });
				i += separator.length();
				start = i;
				continue;
			}
			i++;
		}
		result.add(new int[] { start, text.length() });
		return result;
	}

	private static int endOfString(String text, int quote) throws SyntaxError {
		int i = quote + 1;
		while (i < text.length()) {
			char c = text.charAt(i);
			if (c == '\\') {
				i += 2;
				continue;
			}
			if (c == '"') {
				return i + 1;
			}
			i++;
		}
		throw new SyntaxError("a string without its closing quote", quote);
	}

	private static int[] trim(String text, int start, int end) {
		int s = start;
		int e = end;
		while (s < e && Character.isWhitespace(text.charAt(s))) {
			s++;
		}
		while (e > s && Character.isWhitespace(text.charAt(e - 1))) {
			e--;
		}
		return new int[] { s, e };
	}

}
