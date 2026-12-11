/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey.LiteralKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;

import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.DecisionCondition;
import de.haumacher.ehome.model.runtime.DecisionInput;
import de.haumacher.ehome.model.runtime.DecisionOutput;
import de.haumacher.ehome.model.runtime.DecisionRow;
import de.haumacher.ehome.model.runtime.DecisionTable;
import de.haumacher.ehome.model.runtime.DecisionValue;
import de.haumacher.ehome.model.runtime.Rule;
import de.haumacher.ehome.model.runtime.RuleChoice;
import de.haumacher.ehome.model.runtime.RuleParameter;
import de.haumacher.ehome.model.runtime.RuleState;
import de.haumacher.ehome.model.runtime.RuleStateDatapoint;
import de.haumacher.ehome.monitor.DatapointCodec.Dpt;
import de.haumacher.ehome.monitor.NamedValues;
import de.haumacher.ehome.programming.GroupAddressTypes;
import de.haumacher.ehome.rules.DecisionCells;
import de.haumacher.ehome.rules.DecisionCells.Operand;
import de.haumacher.ehome.rules.DecisionCells.Test;
import de.haumacher.ehome.rules.Node.Fn;
import de.haumacher.ehome.rules.RuleLoader;
import de.haumacher.ehome.rules.RuleText;
import de.haumacher.ehome.rules.RuleText.SyntaxError;

/**
 * The decision table of a rule (haumacher/ehome #249, <code>ehome.runtime:DecisionTable</code>) as
 * reactions and a timer of its rule in the runtime image: the controller sees no table.
 *
 * <h2>Compilation</h2>
 * <p>
 * An input is its expression, <code>coalesce(expression, value)</code> with a value while it is
 * unknown. A condition cell is a condition on its input ({@link DecisionCells}), a row the
 * conjunction of its cells; a row whose cells are all empty is "otherwise", the rows after it never
 * match and are left out. Each output gets one write, <code>if(row1, v1, if(row2, v2, ...
 * vOtherwise))</code>, with <code>onlyOnChange</code>; a row without a value for the output holds it
 * (the output's own value). Without an otherwise row the reaction has the condition <code>row1 or
 * row2 or ...</code>, so that a combination no row matches leaves the outputs unchanged. An input
 * without a value makes the condition have none (homecontrol <code>spec/rules.md</code> 3.3): the
 * outputs hold until it is known, unless the input has a value while unknown.
 * </p>
 * <p>
 * The triggers: the start (boot, image, enable), every datapoint and parameter the table reads, the
 * state datapoint of every other rule it reads with <code>state("id")</code> (the image declares
 * it, 8.8); more than eight triggers are spread over several reactions of the same actions. A table
 * reading a time, sun or history function also gets a timer of one minute, restarted at the start
 * and by itself, which evaluates the table again (4.7 "Following the sun"). A table reading the
 * state of a rule after its own in the rule order, which takes its state at its start without an
 * event (7.5, 8.8), is evaluated again by the same timer 100 ms after the start, once every rule
 * has started. The ids of the timer and reactions never clash with the rule's own: the timer is
 * <code>decisionTable</code>, numbered on where the rule has a timer of that id; the reactions
 * follow the rule's own.
 * </p>
 *
 * <h2>Choices</h2>
 * <p>
 * A bare word in a cell is the name of a choice where the input (or the output) has choices: the
 * states of a rule (<code>state()</code>, <code>state("id")</code>, its id; the state datapoint
 * <code>rule/&lt;id&gt;/state</code>, its position), the choices of a parameter, the named values
 * of a group address of an enumerated datapoint type. A choice is named by its id or value, or by
 * its label in any language, ignoring case. Elsewhere a bare word is a string.
 * </p>
 *
 * <h2>Checks</h2>
 * <p>
 * {@link #fieldProblem(Object, String, Object, boolean)}: the syntax of a cell (an error); a word
 * that is no choice; a row that can never match (after an otherwise row, or with the conditions of
 * an earlier row); a table with rows but no output, without an otherwise row; a row without a value
 * for an output (warnings); the refusals of the controller's loader at the field (through
 * {@link RuleExport#fieldProblem(Object, String, Object, boolean)}, which compiles the field alone,
 * {@link #probe(TLObject, TLObject, TLObject)}).
 * </p>
 */
public final class DecisionTables {

	/** The names of the types of a decision table and its parts. */
	public static final Set<String> TYPES =
		Set.of("DecisionTable", "DecisionInput", "DecisionOutput", "DecisionRow", "DecisionCondition", "DecisionValue");

	/** The id of the timer of a table reading time functions, made unique among the rule's timers. */
	static final String TIMER = "decisionTable";

	/** The period of the timer. */
	static final long PERIOD = 60_000L;

	/** The delay of the evaluation after the start of a table reading the state of a later rule. */
	static final long SETTLE = 100L;

	/** The most triggers of a reaction (spec/rules.md 10.2). */
	private static final int MAX_TRIGGERS = 8;

	/**
	 * A source of a path of the compiled reactions: the path below the reaction with the given
	 * index among the compiled ones.
	 */
	record Mark(int reaction, String suffix, TLObject object, String attribute) {
		// A record.
	}

	/**
	 * A problem of the compiled table: a text that does not parse or a word that is no choice.
	 */
	record Issue(int reaction, String suffix, TLObject object, String attribute, String reason, ResKey message) {
		// A record.
	}

	/**
	 * The table compiled: the timer (or <code>null</code>), the reactions, the sources of their paths
	 * and the problems found.
	 */
	record Compiled(Map<String, Object> timer, List<Map<String, Object>> reactions, List<Mark> marks, List<Issue> issues) {
		// A record.
	}

	/**
	 * The choices of an input or output.
	 *
	 * @param byName
	 *        The nodes of the choices by their names in lower case.
	 * @param names
	 *        The names shown in a message.
	 */
	record Choices(Map<String, Map<String, Object>> byName, List<String> names) {

		static final Choices NONE = new Choices(Map.of(), List.of());

		boolean any() {
			return !byName.isEmpty();
		}
	}

	private final RuleExport _export;

	private final TLObject _project;

	private Map<String, TLObject> _datapoints;

	private final List<Mark> _marks = new ArrayList<>();

	private final List<Issue> _issues = new ArrayList<>();


	/**
	 * Creates a {@link DecisionTables} reading through the given export (the values of a form, the
	 * drafts of a create dialog).
	 */
	DecisionTables(RuleExport export, TLObject project) {
		_export = export;
		_project = project;
	}

	// ---- compiling ---------------------------------------------------------------------------

	/**
	 * Compiles the table of the rule.
	 *
	 * @param timerIds
	 *        The ids of the rule's own timers.
	 */
	Compiled compile(TLObject rule, TLObject table, Set<String> timerIds) {
		_marks.clear();
		_issues.clear();
		List<TLObject> inputs = _export.list(table, "inputs");
		List<TLObject> outputs = _export.list(table, "outputs");
		List<TLObject> rows = _export.list(table, "rows");
		List<Map<String, Object>> reactions = new ArrayList<>();
		if (rows.isEmpty() || outputs.isEmpty()) {
			return new Compiled(null, reactions, List.copyOf(_marks), List.copyOf(_issues));
		}
		List<Map<String, Object>> inputNodes = new ArrayList<>();
		List<Choices> inputChoices = new ArrayList<>();
		for (TLObject input : inputs) {
			Map<String, Object> expression = inputExpression(input);
			Choices choices = choices(expression, rule);
			inputChoices.add(choices);
			inputNodes.add(withUnknown(input, expression, choices));
		}

		// The rows up to the first otherwise row, with their conditions.
		List<TLObject> used = new ArrayList<>();
		List<Map<String, Object>> conditions = new ArrayList<>();
		List<List<String>> cellSuffixes = new ArrayList<>();
		List<List<TLObject>> cellObjects = new ArrayList<>();
		boolean otherwise = false;
		for (TLObject row : rows) {
			List<Map<String, Object>> cells = new ArrayList<>();
			List<TLObject> objects = new ArrayList<>();
			for (int i = 0; i < inputs.size(); i++) {
				TLObject cell = condition(row, inputs.get(i));
				Map<String, Object> node = cell == null ? null
					: cellCondition(cell, inputNodes.get(i), inputChoices.get(i), inputs.get(i));
				if (node != null) {
					cells.add(node);
					objects.add(cell);
				}
			}
			used.add(row);
			if (cells.isEmpty()) {
				otherwise = true;
				conditions.add(null);
				cellSuffixes.add(List.of());
				cellObjects.add(List.of());
				break;
			}
			conditions.add(chain("and", cells));
			cellSuffixes.add(chainSuffixes(cells.size()));
			cellObjects.add(objects);
		}

		Set<String> outputIds = new LinkedHashSet<>();
		for (TLObject output : outputs) {
			String id = _export.reference(output, "datapoint");
			if (id != null) {
				outputIds.add(id);
			}
		}

		// One write per output.
		List<Map<String, Object>> writes = new ArrayList<>();
		List<List<Mark>> writeMarks = new ArrayList<>();
		for (TLObject output : outputs) {
			String id = _export.reference(output, "datapoint");
			if (id == null) {
				continue;
			}
			Choices choices = outputChoices(output, rule);
			List<Mark> marks = new ArrayList<>();
			int last = used.size() - 1;
			Map<String, Object> value = value(used.get(last), output, id, choices, "value" + prefix(last), marks);
			for (int r = last - 1; r >= 0; r--) {
				String at = "value" + prefix(r);
				Map<String, Object> rowValue = value(used.get(r), output, id, choices, at + ".args[1]", marks);
				markCells(marks, at + ".args[0]", cellSuffixes.get(r), cellObjects.get(r));
				value = call("if", copy(conditions.get(r)), rowValue, value);
			}
			Map<String, Object> write = new LinkedHashMap<>();
			write.put("kind", "write");
			write.put("datapoint", id);
			write.put("value", value);
			write.put("onlyOnChange", Boolean.TRUE);
			marks.add(new Mark(-1, "", output, "datapoint"));
			marks.add(new Mark(-1, ".datapoint", output, "datapoint"));
			writes.add(write);
			writeMarks.add(marks);
		}
		if (writes.isEmpty()) {
			return new Compiled(null, reactions, List.copyOf(_marks), List.copyOf(_issues));
		}

		// Without an otherwise row: no write where no row matches.
		Map<String, Object> guard = null;
		List<Mark> guardMarks = new ArrayList<>();
		if (!otherwise) {
			List<Map<String, Object>> all = new ArrayList<>();
			for (Map<String, Object> condition : conditions) {
				all.add(copy(condition));
			}
			guard = chain("or", all);
			List<String> suffixes = chainSuffixes(all.size());
			for (int r = 0; r < all.size(); r++) {
				markCells(guardMarks, "condition" + suffixes.get(r), cellSuffixes.get(r), cellObjects.get(r));
			}
		}

		// What the table reads.
		Set<String> datapoints = new LinkedHashSet<>();
		Set<String> parameters = new LinkedHashSet<>();
		boolean[] time = new boolean[1];
		String ruleId = _export.text(rule, "identifier");
		for (Map<String, Object> write : writes) {
			reads(write.get("value"), ruleId, datapoints, parameters, time);
		}
		reads(guard, ruleId, datapoints, parameters, time);
		datapoints.removeAll(outputIds);

		// The state of a rule starting after this one is set at its start without an event
		// (spec/rules.md 7.5, 8.8): the table is evaluated again once every rule has started.
		boolean late = readsLaterState(rule, datapoints);
		Map<String, Object> timer = null;
		String timerId = null;
		if (time[0] || late) {
			timerId = TIMER;
			for (int n = 2; timerIds.contains(timerId); n++) {
				timerId = TIMER + n;
			}
			timer = new LinkedHashMap<>();
			timer.put("id", timerId);
			timer.put("duration", RuleText.literal("duration", Long.valueOf(PERIOD)));
			if (late) {
				Map<String, Object> settle = new LinkedHashMap<>();
				settle.put("triggers", new ArrayList<>(List.of(start())));
				settle.put("actions", new ArrayList<>(List.of(Map.of("kind", "restartTimer", "timer", timerId,
					"duration", RuleText.literal("duration", Long.valueOf(SETTLE))))));
				_marks.add(new Mark(reactions.size(), "", table, "rows"));
				reactions.add(settle);
			}
			if (time[0]) {
				Map<String, Object> tick = new LinkedHashMap<>();
				tick.put("triggers", new ArrayList<>(late ? List.of(trigger("timer", "timer", timerId))
					: List.of(start(), trigger("timer", "timer", timerId))));
				tick.put("actions", new ArrayList<>(List.of(Map.of("kind", "restartTimer", "timer", timerId))));
				_marks.add(new Mark(reactions.size(), "", table, "rows"));
				reactions.add(tick);
			}
		}
		int first = reactions.size();

		List<Map<String, Object>> triggers = new ArrayList<>();
		triggers.add(start());
		for (String datapoint : datapoints) {
			triggers.add(trigger("datapoint", "datapoint", datapoint));
		}
		for (String parameter : parameters) {
			triggers.add(trigger("parameter", "parameter", parameter));
		}
		if (timerId != null) {
			triggers.add(trigger("timer", "timer", timerId));
		}
		for (int from = 0; from < triggers.size(); from += MAX_TRIGGERS) {
			int index = reactions.size();
			Map<String, Object> reaction = new LinkedHashMap<>();
			reaction.put("triggers", new ArrayList<>(triggers.subList(from, Math.min(triggers.size(), from + MAX_TRIGGERS))));
			if (guard != null) {
				reaction.put("condition", copy(guard));
				_marks.add(new Mark(index, ".condition", table, "rows"));
				for (Mark mark : guardMarks) {
					_marks.add(new Mark(index, "." + mark.suffix(), mark.object(), mark.attribute()));
				}
			}
			List<Object> actions = new ArrayList<>();
			for (int w = 0; w < writes.size(); w++) {
				String at = ".actions[" + actions.size() + "]";
				actions.add(copy(writes.get(w)));
				for (Mark mark : writeMarks.get(w)) {
					_marks.add(new Mark(index, at + (mark.reaction() == -1 ? mark.suffix() : "." + mark.suffix()),
						mark.object(), mark.attribute()));
				}
			}
			reaction.put("actions", actions);
			_marks.add(new Mark(index, "", table, "rows"));
			_marks.add(new Mark(index, ".triggers", table, "rows"));
			reactions.add(reaction);
		}
		// A problem at the first reaction of the table, where the loader would refuse first.
		List<Issue> issues = new ArrayList<>();
		for (Issue issue : _issues) {
			issues.add(new Issue(first, "", issue.object(), issue.attribute(), issue.reason(), issue.message()));
		}
		_issues.clear();
		_issues.addAll(issues);
		return new Compiled(timer, reactions, List.copyOf(_marks), List.copyOf(_issues));
	}

	/** The suffix of the path of the value of row r in the chain of ifs: <code>.args[2]</code> r times. */
	private static String prefix(int r) {
		return ".args[2]".repeat(r);
	}

	/**
	 * The suffixes of the paths of the n operands of a left-nested chain of a binary operator:
	 * <code>.left.left</code>, <code>.left.right</code>, <code>.right</code> for three.
	 */
	private static List<String> chainSuffixes(int n) {
		List<String> result = new ArrayList<>();
		for (int j = 1; j <= n; j++) {
			if (n == 1) {
				result.add("");
			} else if (j == 1) {
				result.add(".left".repeat(n - 1));
			} else {
				result.add(".left".repeat(n - j) + ".right");
			}
		}
		return result;
	}

	/** Marks the paths of the cells of a row's condition below the given base path. */
	private static void markCells(List<Mark> marks, String base, List<String> suffixes, List<TLObject> cells) {
		for (int c = 0; c < cells.size(); c++) {
			marks.add(new Mark(-2, base + suffixes.get(c), cells.get(c), "text"));
		}
	}

	/** A left-nested chain of a binary operator over the nodes; the node itself for one. */
	private static Map<String, Object> chain(String op, List<Map<String, Object>> nodes) {
		Map<String, Object> result = nodes.get(0);
		for (int i = 1; i < nodes.size(); i++) {
			result = DecisionCells.binary(op, result, nodes.get(i));
		}
		return result;
	}

	private static Map<String, Object> call(String function, Map<String, Object>... args) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("kind", "call");
		result.put("function", function);
		result.put("args", new ArrayList<>(List.of(args)));
		return result;
	}

	private static <T> T copy(T node) {
		return DecisionCells.copy(node);
	}

	private static Map<String, Object> start() {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("kind", "start");
		return result;
	}

	private static Map<String, Object> trigger(String kind, String member, String id) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("kind", kind);
		result.put(member, id);
		return result;
	}

	/**
	 * Whether the table of the rule reads the state datapoint of a rule after it in the rule order,
	 * which takes its state at its start quietly, after the start of the table's rule.
	 */
	private boolean readsLaterState(TLObject rule, Set<String> datapoints) {
		if (_project == null) {
			return false;
		}
		List<String> order = new ArrayList<>();
		for (TLObject other : RuleExport.orderedRules(_project)) {
			order.add(((Rule) other).getIdentifier());
		}
		int own = order.indexOf(_export.text(rule, "identifier"));
		for (int i = own + 1; i < order.size(); i++) {
			if (order.get(i) != null && datapoints.contains(RuleLoader.stateDatapointName(order.get(i)))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Collects what the node reads: the datapoints, the parameters, the state datapoints of the
	 * other rules it reads with <code>state("id")</code>; whether it reads a time, sun or history
	 * function or the remaining time of a timer.
	 */
	private static void reads(Object node, String ruleId, Set<String> datapoints, Set<String> parameters, boolean[] time) {
		if (node instanceof Map<?, ?> map) {
			Object kind = map.get("kind");
			if ("datapoint".equals(kind) && map.get("name") instanceof String name) {
				datapoints.add(name);
			} else if ("parameter".equals(kind) && map.get("id") instanceof String id) {
				parameters.add(id);
			} else if ("call".equals(kind) && map.get("function") instanceof String name) {
				Fn fn = Fn.fromName(name);
				if (fn != null && (fn.isTime() || fn.isHistory() || fn == Fn.REMAINING)) {
					time[0] = true;
				}
				if (fn == Fn.STATE && map.get("args") instanceof List<?> args && args.size() == 1
					&& args.get(0) instanceof Map<?, ?> literal && literal.get("value") instanceof String other
					&& !other.equals(ruleId)) {
					datapoints.add(RuleLoader.stateDatapointName(other));
				}
			}
			for (Object value : map.values()) {
				reads(value, ruleId, datapoints, parameters, time);
			}
		} else if (node instanceof List<?> list) {
			for (Object item : list) {
				reads(item, ruleId, datapoints, parameters, time);
			}
		}
	}

	// ---- the field of a single part ----------------------------------------------------------

	/**
	 * A reaction checking the given part of the table alone (the focused check of a field,
	 * {@link RuleExport#fieldProblem(Object, String, Object, boolean)}): a condition cell as the
	 * condition of a reaction, a value as the write of its output, an input as the message of a log
	 * action, an output as a write of its own value; <code>null</code> for another part.
	 */
	Compiled probe(TLObject rule, TLObject table, TLObject target) {
		_marks.clear();
		_issues.clear();
		Map<String, Object> reaction = new LinkedHashMap<>();
		reaction.put("triggers", new ArrayList<>(List.of(start())));
		List<Object> actions = new ArrayList<>();
		if (target instanceof DecisionCondition cell) {
			TLObject input = cell.getInput();
			if (input == null) {
				return null;
			}
			Map<String, Object> expression = inputExpression(input);
			Choices choices = choices(expression, rule);
			Map<String, Object> node = cellCondition(cell, withUnknown(input, expression, choices), choices, input);
			if (node == null) {
				return null;
			}
			reaction.put("condition", node);
			_marks.add(new Mark(0, ".condition", cell, "text"));
		} else if (target instanceof DecisionValue cell) {
			TLObject output = cell.getOutput();
			String id = output == null ? null : _export.reference(output, "datapoint");
			String text = _export.text(cell, "value");
			if (id == null || text == null) {
				return null;
			}
			Map<String, Object> value = operand(text, outputChoices(output, rule), cell, "value");
			actions.add(Map.of("kind", "write", "datapoint", id, "value", value));
			_marks.add(new Mark(0, ".actions[0]", cell, "value"));
			_marks.add(new Mark(0, ".actions[0].value", cell, "value"));
			_marks.add(new Mark(0, ".actions[0].datapoint", output, "datapoint"));
		} else if (target instanceof DecisionInput input) {
			Map<String, Object> expression = inputExpression(input);
			Map<String, Object> node = withUnknown(input, expression, choices(expression, rule));
			actions.add(Map.of("kind", "log", "level", "info", "message", List.of(node)));
			boolean unknown = _export.text(input, "unknownValue") != null;
			_marks.add(new Mark(0, ".actions[0].message[0]", input, unknown ? "unknownValue" : "expression"));
			if (unknown) {
				_marks.add(new Mark(0, ".actions[0].message[0].args[0]", input, "expression"));
			}
		} else if (target instanceof DecisionOutput output) {
			String id = _export.reference(output, "datapoint");
			if (id == null) {
				return null;
			}
			actions.add(Map.of("kind", "write", "datapoint", id, "value", Map.of("kind", "datapoint", "name", id)));
			_marks.add(new Mark(0, ".actions[0]", output, "datapoint"));
			_marks.add(new Mark(0, ".actions[0].datapoint", output, "datapoint"));
		} else {
			return null;
		}
		reaction.put("actions", actions);
		return new Compiled(null, List.of(reaction), List.copyOf(_marks), List.copyOf(_issues));
	}

	// ---- inputs, cells, values ---------------------------------------------------------------

	/** The expression of an input; a text that does not parse is a problem, the string of its text. */
	private Map<String, Object> inputExpression(TLObject input) {
		String text = _export.text(input, "expression");
		if (text == null) {
			issue(input, "expression", "malformed: an input without an expression", null);
			return RuleText.literal("string", "");
		}
		try {
			return RuleText.parse(text);
		} catch (SyntaxError ex) {
			issue(input, "expression", "malformed: " + ex.describe(), null);
			return RuleText.literal("string", text);
		}
	}

	/** The input's expression with its value while unknown: <code>coalesce(expression, value)</code>. */
	private Map<String, Object> withUnknown(TLObject input, Map<String, Object> expression, Choices choices) {
		String unknown = _export.text(input, "unknownValue");
		if (unknown == null) {
			return expression;
		}
		return call("coalesce", expression, operand(unknown, choices, input, "unknownValue"));
	}

	/** The cell of the row on the input, <code>null</code> for none. */
	private TLObject condition(TLObject row, TLObject input) {
		for (TLObject cell : _export.list(row, "conditions")) {
			if (cell instanceof DecisionCondition condition && condition.getInput() == input) {
				return cell;
			}
		}
		return null;
	}

	/** The value cell of the row for the output, <code>null</code> for none. */
	private TLObject valueCell(TLObject row, TLObject output) {
		for (TLObject cell : _export.list(row, "values")) {
			if (cell instanceof DecisionValue value && value.getOutput() == output) {
				return cell;
			}
		}
		return null;
	}

	/** The condition of a cell on its input, <code>null</code> for any value. */
	private Map<String, Object> cellCondition(TLObject cell, Map<String, Object> input, Choices choices, TLObject inputObject) {
		String text = _export.text(cell, "text");
		if (text == null) {
			return null;
		}
		List<Test> tests;
		try {
			tests = DecisionCells.parse(text);
		} catch (SyntaxError ex) {
			issue(cell, "text", "malformed: " + ex.describe(), null);
			return RuleText.literal("string", text);
		}
		try {
			return DecisionCells.condition(tests, input, operand -> resolve(operand, choices, cell, "text"));
		} catch (SyntaxError ex) {
			// Not thrown: the resolver reports and substitutes.
			return RuleText.literal("string", text);
		}
	}

	/** The value of the row for the output: the value cell, else the output's own value (it holds). */
	private Map<String, Object> value(TLObject row, TLObject output, String id, Choices choices, String suffix, List<Mark> marks) {
		TLObject cell = valueCell(row, output);
		String text = cell == null ? null : _export.text(cell, "value");
		if (text == null) {
			marks.add(new Mark(-2, suffix, row, "values"));
			Map<String, Object> self = new LinkedHashMap<>();
			self.put("kind", "datapoint");
			self.put("name", id);
			return self;
		}
		marks.add(new Mark(-2, suffix, cell, "value"));
		return operand(text, choices, cell, "value");
	}

	/** The node of a whole text as one operand (a value, a value while unknown). */
	private Map<String, Object> operand(String text, Choices choices, TLObject obj, String attribute) {
		Operand operand;
		try {
			operand = DecisionCells.value(text);
		} catch (SyntaxError ex) {
			issue(obj, attribute, "malformed: " + ex.describe(), null);
			return RuleText.literal("string", text);
		}
		return resolve(operand, choices, obj, attribute);
	}

	/**
	 * The node of an operand: a choice; else the expression; else (a bare word) a string where the
	 * input has no choices, a problem where it has.
	 */
	private Map<String, Object> resolve(Operand operand, Choices choices, TLObject obj, String attribute) {
		String text = operand.text();
		Map<String, Object> choice = choices.byName().get(text.toLowerCase(Locale.ROOT));
		if (choice != null) {
			return copy(choice);
		}
		if (choices.any() && DecisionCells.isWord(text) && !text.equals("true") && !text.equals("false")) {
			issue(obj, attribute, "not a choice: " + text,
				I18NConstants.DECISION_NOT_A_CHOICE__VALUE_CHOICES.fill(text, String.join(", ", choices.names())));
			return RuleText.literal("string", text);
		}
		return DecisionCells.defaultNode(operand, Map.of());
	}

	private void issue(TLObject obj, String attribute, String reason, ResKey message) {
		_issues.add(new Issue(-1, "", obj, attribute, reason, message));
	}

	/**
	 * The words of the given text no choice of the given input stands for, as the message of the
	 * field; <code>null</code> for none.
	 */
	private ResKey choiceProblem(String text, boolean cell, Choices choices) {
		if (!choices.any() || text == null) {
			return null;
		}
		List<Operand> operands = new ArrayList<>();
		try {
			if (cell) {
				for (Test test : DecisionCells.parse(text)) {
					if (test instanceof DecisionCells.Compare compare) {
						operands.add(compare.operand());
					} else {
						operands.add(((DecisionCells.Range) test).low());
						operands.add(((DecisionCells.Range) test).high());
					}
				}
			} else {
				operands.add(DecisionCells.value(text));
			}
		} catch (SyntaxError ex) {
			return null;
		}
		for (Operand operand : operands) {
			String word = operand.text();
			if (!choices.byName().containsKey(word.toLowerCase(Locale.ROOT)) && DecisionCells.isWord(word)
				&& !word.equals("true") && !word.equals("false")) {
				return I18NConstants.DECISION_NOT_A_CHOICE__VALUE_CHOICES.fill(word, String.join(", ", choices.names()));
			}
		}
		return null;
	}

	// ---- choices -----------------------------------------------------------------------------

	private Map<String, TLObject> datapoints() {
		if (_datapoints == null) {
			_datapoints = _project == null ? Map.of() : RuleReferences.datapoints(_project);
		}
		return _datapoints;
	}

	/** The choices of an input with the given expression in the given rule. */
	Choices choices(Map<String, Object> expression, TLObject rule) {
		Object kind = expression.get("kind");
		if ("datapoint".equals(kind) && expression.get("name") instanceof String name) {
			return datapointChoices(datapoints().get(name));
		}
		if ("parameter".equals(kind) && expression.get("id") instanceof String id) {
			for (TLObject parameter : RuleExport.objects(((Rule) rule).getParameters())) {
				if (id.equals(((RuleParameter) parameter).getIdentifier())) {
					return parameterChoices((RuleParameter) parameter);
				}
			}
			return Choices.NONE;
		}
		if ("call".equals(kind) && "state".equals(expression.get("function")) && expression.get("args") instanceof List<?> args) {
			TLObject owner = null;
			if (args.isEmpty()) {
				owner = rule;
			} else if (args.get(0) instanceof Map<?, ?> literal && literal.get("value") instanceof String id && _project != null) {
				for (TLObject other : RuleExport.objects(((Project) _project).getRules())) {
					if (id.equals(((Rule) other).getIdentifier())) {
						owner = other;
					}
				}
			}
			return owner == null ? Choices.NONE : stateChoices(owner, false);
		}
		return Choices.NONE;
	}

	/** The choices of an output. */
	private Choices outputChoices(TLObject output, TLObject rule) {
		return _export.get(output, "datapoint") instanceof TLObject datapoint ? datapointChoices(datapoint) : Choices.NONE;
	}

	private Choices datapointChoices(TLObject datapoint) {
		if (datapoint instanceof RuleStateDatapoint && datapoint.tContainer() != null) {
			return stateChoices(datapoint.tContainer(), true);
		}
		if (datapoint instanceof RuleParameter parameter) {
			return parameterChoices(parameter);
		}
		if (datapoint != null && Pages.isGroupAddress(datapoint)) {
			Dpt dpt = GroupAddressTypes.effective(datapoint);
			if (dpt == null || !NamedValues.has(dpt)) {
				return Choices.NONE;
			}
			Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
			List<String> names = new ArrayList<>();
			List<Locale> locales = new ArrayList<>(ResourcesModule.getInstance().getSupportedLocales());
			locales.add(Locale.ENGLISH);
			for (Locale locale : locales) {
				for (NamedValues.Named named : NamedValues.of(dpt, locale, n -> null)) {
					if (named.text() == null) {
						continue;
					}
					Map<String, Object> node = RuleText.literal("integer", Long.valueOf(named.value()));
					if (byName.putIfAbsent(named.text().trim().toLowerCase(Locale.ROOT), node) == null
						&& locale.getLanguage().equals(Resources.getInstance().getLocale().getLanguage())) {
						names.add(named.text().trim());
					}
				}
			}
			return new Choices(byName, names.isEmpty() ? new ArrayList<>(byName.keySet()) : names);
		}
		return Choices.NONE;
	}

	/**
	 * The states of the rule as choices: their ids (or labels) to the id as a string
	 * (<code>state()</code>), or to the position as an integer (the state datapoint).
	 */
	private static Choices stateChoices(TLObject rule, boolean position) {
		Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
		List<String> names = new ArrayList<>();
		List<TLObject> states = RuleExport.objects(((Rule) rule).getStates());
		for (int i = 0; i < states.size(); i++) {
			RuleState state = (RuleState) states.get(i);
			String id = state.getIdentifier();
			if (id == null) {
				continue;
			}
			Map<String, Object> node = position ? RuleText.literal("integer", Long.valueOf(i)) : RuleText.literal("string", id);
			byName.putIfAbsent(id.toLowerCase(Locale.ROOT), node);
			for (String label : texts(state.getLabel())) {
				byName.putIfAbsent(label.toLowerCase(Locale.ROOT), node);
			}
			names.add(id);
		}
		return new Choices(byName, names);
	}

	private static Choices parameterChoices(RuleParameter parameter) {
		Map<String, Map<String, Object>> byName = new LinkedHashMap<>();
		List<String> names = new ArrayList<>();
		for (TLObject obj : RuleExport.objects(parameter.getChoices())) {
			RuleChoice choice = (RuleChoice) obj;
			String valueText = choice.getValue();
			if (valueText == null) {
				continue;
			}
			Map<String, Object> node;
			try {
				node = RuleText.parse(valueText);
			} catch (SyntaxError ex) {
				continue;
			}
			byName.putIfAbsent(valueText.trim().toLowerCase(Locale.ROOT), node);
			if ("literal".equals(node.get("kind")) && node.get("value") instanceof String string) {
				byName.putIfAbsent(string.toLowerCase(Locale.ROOT), node);
			}
			List<String> labels = texts(choice.getTitle());
			if (choice.getLabel() != null && !choice.getLabel().isBlank()) {
				labels.add(choice.getLabel().trim());
			}
			for (String label : labels) {
				byName.putIfAbsent(label.toLowerCase(Locale.ROOT), node);
			}
			names.add(labels.isEmpty() ? valueText : labels.get(0));
		}
		return new Choices(byName, names);
	}

	/** The texts of a multilingual label in all its languages. */
	static List<String> texts(ResKey key) {
		List<String> result = new ArrayList<>();
		if (key instanceof LiteralKey literal) {
			for (String text : literal.getTranslations().values()) {
				if (text != null && !text.isBlank() && !result.contains(text.trim())) {
					result.add(text.trim());
				}
			}
		} else if (key != null) {
			String text = Resources.getInstance().getString(key, null);
			if (text != null && !text.isBlank()) {
				result.add(text.trim());
			}
		}
		return result;
	}

	// ---- checks ------------------------------------------------------------------------------

	/**
	 * Why the value of a field of a part of a decision table is refused; <code>null</code> if it is
	 * not.
	 *
	 * @param obj
	 *        The part (in a form the form's object).
	 * @param attribute
	 *        The name of the field's attribute.
	 * @param value
	 *        The value of the field.
	 * @param syntax
	 *        <code>true</code> for the syntax of the field's text (an error), <code>false</code> for
	 *        the other problems (warnings).
	 */
	public static ResKey fieldProblem(Object obj, String attribute, Object value, boolean syntax) {
		TLObject stored = obj instanceof TLFormObjectBase form ? form.getEditedObject()
			: obj instanceof TLObject object ? object : null;
		if (stored == null || !stored.tValid()) {
			return null;
		}
		String text = value == null || value.toString().isBlank() ? null : value.toString().trim();
		if (syntax) {
			return syntaxProblem(stored, attribute, text);
		}
		ResKey syntaxProblem = syntaxProblem(stored, attribute, text);
		if (syntaxProblem != null) {
			// A cell of the grid keeps what was typed and shows its problem: the grid edits in place,
			// where a refused value would be lost.
			return isCell(stored, attribute) ? syntaxProblem : null;
		}
		ResKey problem = tableProblem(stored, attribute, text);
		if (problem != null || stored instanceof DecisionTable || stored instanceof DecisionRow) {
			return problem;
		}
		return RuleExport.fieldProblem(obj, attribute, value, false);
	}

	private static boolean isCell(TLObject obj, String attribute) {
		return (obj instanceof DecisionCondition && attribute.equals("text"))
			|| (obj instanceof DecisionValue && attribute.equals("value"));
	}

	private static ResKey syntaxProblem(TLObject obj, String attribute, String text) {
		if (text == null) {
			return null;
		}
		try {
			if (obj instanceof DecisionCondition && attribute.equals("text")) {
				DecisionCells.parse(text);
			} else if ((obj instanceof DecisionValue && attribute.equals("value"))
				|| (obj instanceof DecisionInput && attribute.equals("unknownValue"))) {
				DecisionCells.value(text);
			} else if (obj instanceof DecisionInput && attribute.equals("expression")) {
				RuleText.parse(text);
			}
			return null;
		} catch (SyntaxError ex) {
			return I18NConstants.RULE_SYNTAX__REASON.fill(ex.describe());
		}
	}

	/** The problems E-Home finds in a table beyond the controller's loader. */
	private static ResKey tableProblem(TLObject obj, String attribute, String text) {
		TLObject rule = rule(obj);
		TLObject project = rule == null ? null : RuntimeFunctions.project(rule);
		if (rule == null) {
			return null;
		}
		DecisionTables tables = new DecisionTables(new RuleExport(), project);
		if (obj instanceof DecisionCondition cell && attribute.equals("text")) {
			TLObject input = cell.getInput();
			return input == null ? null : tables.choiceProblem(text, true, tables.inputChoices(input, rule));
		}
		if (obj instanceof DecisionInput input && attribute.equals("unknownValue")) {
			return tables.choiceProblem(text, false, tables.inputChoices(input, rule));
		}
		if (obj instanceof DecisionValue cell && attribute.equals("value")) {
			TLObject output = cell.getOutput();
			return output == null ? null : tables.choiceProblem(text, false, tables.outputChoices(output, rule));
		}
		if (obj instanceof DecisionTable table) {
			if (attribute.equals("outputs") && !table.getRows().isEmpty() && table.getOutputs().isEmpty()) {
				return I18NConstants.DECISION_NO_OUTPUT;
			}
			if (attribute.equals("rows") && !table.getRows().isEmpty()) {
				for (DecisionRow row : table.getRows()) {
					if (isOtherwise(row, table)) {
						return null;
					}
				}
				return I18NConstants.DECISION_NO_OTHERWISE;
			}
			return null;
		}
		if (obj instanceof DecisionRow row && obj.tContainer() instanceof DecisionTable table) {
			if (attribute.equals("conditions")) {
				return tables.neverMatches(row, table, rule);
			}
			if (attribute.equals("values")) {
				List<String> missing = new ArrayList<>();
				for (DecisionOutput output : table.getOutputs()) {
					TLObject cell = tables.valueCell(row, output);
					if (cell == null || ((DecisionValue) cell).getValue() == null || ((DecisionValue) cell).getValue().isBlank()) {
						missing.add(label(output));
					}
				}
				return missing.isEmpty() ? null : I18NConstants.DECISION_VALUE_MISSING__OUTPUTS.fill(String.join(", ", missing));
			}
		}
		return null;
	}

	private Choices inputChoices(TLObject input, TLObject rule) {
		String text = ((DecisionInput) input).getExpression();
		if (text == null) {
			return Choices.NONE;
		}
		try {
			return choices(RuleText.parse(text), rule);
		} catch (SyntaxError ex) {
			return Choices.NONE;
		}
	}

	/**
	 * Why the row never matches: an otherwise row before it, or an earlier row with the same
	 * conditions; <code>null</code> if it may match.
	 */
	private ResKey neverMatches(DecisionRow row, DecisionTable table, TLObject rule) {
		List<? extends DecisionRow> rows = table.getRows();
		int index = rows.indexOf(row);
		if (index < 0) {
			return null;
		}
		List<String> key = conditionKey(row, table, rule);
		for (int r = 0; r < index; r++) {
			DecisionRow earlier = rows.get(r);
			if (isOtherwise(earlier, table)) {
				return I18NConstants.DECISION_ROW_AFTER_OTHERWISE__ROW.fill(Integer.valueOf(r + 1));
			}
			if (key.equals(conditionKey(earlier, table, rule))) {
				return I18NConstants.DECISION_ROW_DUPLICATE__ROW.fill(Integer.valueOf(r + 1));
			}
		}
		return null;
	}

	/** The conditions of a row in canonical form, one per input ("" for any). */
	private List<String> conditionKey(DecisionRow row, DecisionTable table, TLObject rule) {
		List<String> result = new ArrayList<>();
		Map<String, Object> placeholder = Map.of("kind", "datapoint", "name", "_");
		for (DecisionInput input : table.getInputs()) {
			TLObject cell = condition(row, input);
			String text = cell == null ? null : ((DecisionCondition) cell).getText();
			if (DecisionCells.isAny(text)) {
				result.add("");
				continue;
			}
			Choices choices = inputChoices(input, rule);
			try {
				Map<String, Object> node = DecisionCells.condition(DecisionCells.parse(text), placeholder,
					operand -> choices.byName().getOrDefault(operand.text().toLowerCase(Locale.ROOT),
						DecisionCells.defaultNode(operand, Map.of())));
				result.add(RuleText.print(node));
			} catch (SyntaxError ex) {
				result.add(text.trim());
			}
		}
		return result;
	}

	/** Whether all cells of the row are empty. */
	static boolean isOtherwise(DecisionRow row, DecisionTable table) {
		for (DecisionCondition cell : row.getConditions()) {
			if (table.getInputs().contains(cell.getInput()) && !DecisionCells.isAny(cell.getText())) {
				return false;
			}
		}
		return true;
	}

	/** The rule of a part of a decision table, <code>null</code> outside a rule. */
	static TLObject rule(TLObject part) {
		for (TLObject node = part; node != null; node = node.tContainer()) {
			if (node instanceof Rule) {
				return node;
			}
		}
		return null;
	}

	// ---- the cells of the grid ---------------------------------------------------------------

	/**
	 * The text of the cell of the row in the column of the given input (its condition) or output
	 * (its value); <code>null</code> for an empty cell.
	 */
	public static String cellText(TLObject row, TLObject column) {
		if (!(row instanceof DecisionRow typed)) {
			return null;
		}
		if (column instanceof DecisionInput input) {
			for (DecisionCondition cell : typed.getConditions()) {
				if (cell.getInput() == input) {
					return cell.getText();
				}
			}
		} else if (column instanceof DecisionOutput output) {
			for (DecisionValue cell : typed.getValues()) {
				if (cell.getOutput() == output) {
					return cell.getValue();
				}
			}
		}
		return null;
	}

	/**
	 * Sets the text of the cell of the row in the given column, creating the cell where the row has
	 * none; the caller provides the transaction.
	 */
	public static void setCellText(TLObject row, TLObject column, Object value) {
		String text = value == null || value.toString().isBlank() ? null : value.toString().trim();
		DecisionRow typed = (DecisionRow) row;
		if (column instanceof DecisionInput input) {
			for (DecisionCondition cell : typed.getConditions()) {
				if (cell.getInput() == input) {
					cell.setText(text);
					return;
				}
			}
			if (text != null) {
				DecisionCondition cell = (DecisionCondition) RuleFunctions.create(typed, "conditions", type("DecisionCondition"));
				cell.setInput(input);
				cell.setText(text);
			}
		} else if (column instanceof DecisionOutput output) {
			for (DecisionValue cell : typed.getValues()) {
				if (cell.getOutput() == output) {
					cell.setValue(text);
					return;
				}
			}
			if (text != null) {
				DecisionValue cell = (DecisionValue) RuleFunctions.create(typed, "values", type("DecisionValue"));
				cell.setOutput(output);
				cell.setValue(text);
			}
		}
	}

	private static TLClass type(String name) {
		return (TLClass) TLModelUtil.findType("ehome.runtime:" + name);
	}

	/**
	 * The heading of the column of an input or output: its label, else its expression or datapoint.
	 */
	public static String label(TLObject column) {
		if (column instanceof DecisionInput input) {
			String label = input.getLabel() == null ? null : Resources.getInstance().getString(input.getLabel(), null);
			return label != null && !label.isBlank() ? label : String.valueOf(input.getExpression());
		}
		if (column instanceof DecisionOutput output) {
			String label = output.getLabel() == null ? null : Resources.getInstance().getString(output.getLabel(), null);
			if (label != null && !label.isBlank()) {
				return label;
			}
			return output.getDatapoint() == null ? "" : DatapointNames.name(output.getDatapoint());
		}
		return "";
	}

	/**
	 * The problem of the cell of the row in the given column for the user, <code>null</code> for
	 * none: its syntax, then the other problems of its field.
	 */
	public static ResKey cellProblem(TLObject row, TLObject column) {
		if (!(row instanceof DecisionRow typed)) {
			return null;
		}
		TLObject cell = null;
		String attribute = null;
		Object value = null;
		if (column instanceof DecisionInput input) {
			for (DecisionCondition condition : typed.getConditions()) {
				if (condition.getInput() == input) {
					cell = condition;
					attribute = "text";
					value = condition.getText();
				}
			}
		} else if (column instanceof DecisionOutput output) {
			for (DecisionValue cellValue : typed.getValues()) {
				if (cellValue.getOutput() == output) {
					cell = cellValue;
					attribute = "value";
					value = cellValue.getValue();
				}
			}
		}
		if (cell == null || value == null) {
			return null;
		}
		ResKey problem = fieldProblem(cell, attribute, value, true);
		return problem != null ? problem : fieldProblem(cell, attribute, value, false);
	}

	/**
	 * The problem of the row as a whole for the user (it never matches, a value is missing),
	 * <code>null</code> for none.
	 */
	public static ResKey rowProblem(TLObject row) {
		if (!(row instanceof DecisionRow typed) || !row.tValid()) {
			return null;
		}
		ResKey problem = fieldProblem(typed, "conditions", typed.getConditions(), false);
		return problem != null ? problem : fieldProblem(typed, "values", typed.getValues(), false);
	}

}
