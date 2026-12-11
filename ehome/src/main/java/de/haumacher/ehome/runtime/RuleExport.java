/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey.LiteralKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;

import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.Rule;
import de.haumacher.ehome.model.runtime.RuleParameter;
import de.haumacher.ehome.rules.RuleLoader;
import de.haumacher.ehome.rules.RuleLoader.LoadException;
import de.haumacher.ehome.rules.RuleText;
import de.haumacher.ehome.rules.RuleText.SyntaxError;
import de.haumacher.ehome.rules.Schedule;
import de.haumacher.ehome.rules.Type;

/**
 * The rules and schedule entries of a project (<code>ehome.runtime:Rule</code>,
 * <code>ehome.runtime:ScheduleEntry</code>, haumacher/ehome #57) as the members <code>rules</code> and
 * <code>schedules</code> of the runtime image (homecontrol <code>spec/rules.md</code> 2,
 * <code>spec/schedules.md</code> 2).
 *
 * <p>
 * The expressions and literal values the model stores as text are parsed into the JSON of the image
 * ({@link RuleText}); a text that does not parse is a {@link #getProblems() problem} with its path,
 * and the image carries the text itself at that path. Members at their default are left out. Every
 * path written is recorded with the object and attribute it stems from ({@link #sourceAt(String)}),
 * so that a refusal of the image is shown at the field the user edits.
 * </p>
 *
 * <p>
 * The check of a single field while it is edited ({@link #fieldProblem(Object, String, Object, boolean)})
 * exports a <i>focused</i> image: the rule of the field with the field's object and its containers in
 * full and everything else reduced to what the field needs (the ids and types of the declarations,
 * the ids and states of the other rules), so that a problem elsewhere does not hide the field's own.
 * </p>
 */
public final class RuleExport {

	/**
	 * The object and attribute a path of the image stems from; the attribute is <code>null</code>
	 * for the object as a whole.
	 */
	public record Source(TLObject object, String attribute) {
		// A record.
	}

	/**
	 * A text that does not parse (or a word of a decision table that is no choice): its path, the
	 * reason, the field, and the message for the user (<code>null</code>: the syntax of the reason).
	 */
	public record Problem(String path, String reason, Source source, ResKey message) {

		/**
		 * A text that does not parse.
		 */
		public Problem(String path, String reason, Source source) {
			this(path, reason, source, null);
		}
	}

	private final Map<String, Source> _sources = new HashMap<>();

	/**
	 * The paths of the plans of the timelines that have the most plans the controller takes and days
	 * without plan, whose empty plan is one too many, with the number of their own plans.
	 */
	private final Map<String, Integer> _overfull = new HashMap<>();

	private final List<Problem> _problems = new ArrayList<>();

	/** The object of the checked field (the stored one), <code>null</code> for a full export. */
	private TLObject _target;

	/** The values entered in the form for {@link #_target}, <code>null</code> for the stored ones. */
	private TLObject _overlay;

	private String _attribute;

	private Object _value;

	/** {@link #_target} and its containers. */
	private Set<TLObject> _chain;

	/** The project exported: the references of the rules and entries name their targets by ids of its image. */
	private TLObject _project;

	/**
	 * Whether the rules are exported as the definitions of the assistant: a decision table as such
	 * (member <code>decisionTable</code>), not compiled into reactions.
	 */
	private boolean _definitions;

	/**
	 * Creates a {@link RuleExport} for the whole project.
	 */
	public RuleExport() {
		// Full export.
	}

	/**
	 * A {@link RuleExport} of the rules as definitions of the assistant (haumacher/ehome #128): as
	 * the image, but a decision table (haumacher/ehome #249) as the member <code>decisionTable</code>
	 * of its rule, its cells as text, instead of compiled into reactions and a timer.
	 */
	public static RuleExport definitions() {
		RuleExport result = new RuleExport();
		result._definitions = true;
		return result;
	}

	/**
	 * The problems found: texts that do not parse.
	 */
	public List<Problem> getProblems() {
		return _problems;
	}

	/**
	 * The object and attribute the given path of the image stems from: the one of the longest
	 * written path the given path starts with; <code>null</code> outside the rules and schedules.
	 */
	public Source sourceAt(String path) {
		if (path == null) {
			return null;
		}
		String current = path;
		while (!current.isEmpty()) {
			Source source = _sources.get(current);
			if (source != null) {
				return source.attribute() == null ? new Source(source.object(), primary(source.object())) : source;
			}
			int cut = Math.max(current.lastIndexOf('.'), current.lastIndexOf('['));
			if (cut <= 0) {
				return null;
			}
			current = current.substring(0, cut);
		}
		return null;
	}

	/**
	 * The object and attribute a refusal with the given path and text stems from: as
	 * {@link #sourceAt(String)}, but a missing member of an object (<code>member 'value'
	 * missing</code>) is shown at the field of that member.
	 */
	public Source sourceAt(String path, String text) {
		Source source = sourceAt(path);
		if (source != null && text != null && "TimelinePoint".equals(source.object().tType().getName())) {
			// A refusal of a point as a whole is shown at the field it is about.
			if (text.startsWith("a point has 'time' or 'sun'")) {
				return new Source(source.object(), "sun");
			}
			if (text.startsWith("notBefore ")) {
				return new Source(source.object(), "notBefore");
			}
		}
		Matcher missing = MISSING.matcher(text == null ? "" : text);
		if (source != null && _sources.get(path) != null && _sources.get(path).attribute() == null && missing.matches()) {
			String member = missing.group(1);
			return new Source(source.object(), member.equals("id") ? "identifier" : member);
		}
		return source;
	}

	private static final Pattern MISSING = Pattern.compile("member '([A-Za-z]+)' missing.*");

	/**
	 * The field a refusal of the object as a whole is shown at.
	 */
	private static String primary(TLObject obj) {
		switch (obj.tType().getName()) {
			case "RuleParameter":
				return "default";
			case "RuleChoice":
				return "value";
			case "RuleTimer":
				return "duration";
			case "Reaction":
				return "condition";
			case "DatapointTrigger":
			case "WriteAction":
				return "datapoint";
			case "MatchTrigger":
				return "condition";
			case "ScheduleTrigger":
				return "schedule";
			case "TimerTrigger":
			case "StartTimerAction":
			case "RestartTimerAction":
			case "CancelTimerAction":
				return "timer";
			case "StartTrigger":
				return "onBoot";
			case "ParameterTrigger":
			case "SetParameterAction":
				return "parameter";
			case "LogAction":
				return "message";
			case "TimelinePoint":
				return "time";
			case "RuleTimeline":
				return "adjustable";
			case "DecisionTable":
				return "rows";
			case "DecisionRow":
				return "conditions";
			case "DecisionInput":
				return "expression";
			case "DecisionOutput":
				return "datapoint";
			case "DecisionCondition":
				return "text";
			case "DecisionValue":
				return "value";
			default:
				return "identifier";
		}
	}

	// ---- the project -------------------------------------------------------------------------

	/**
	 * The rules of the project (in their order, <code>Rule#order</code>, then their position) as the
	 * member <code>rules</code>; <code>null</code> for none.
	 */
	public List<Object> rules(TLObject project) {
		_project = project;
		List<TLObject> rules = orderedRules(project);
		if (rules.isEmpty()) {
			return null;
		}
		List<Object> result = new ArrayList<>();
		for (TLObject rule : rules) {
			result.add(rule(rule, "rules[" + result.size() + "]"));
		}
		return result;
	}

	/**
	 * The rules of the project in the rule order: by <code>order</code> (rules without one last),
	 * then by their position.
	 */
	public static List<TLObject> orderedRules(TLObject project) {
		List<TLObject> rules = objects(((Project) project).getRules());
		rules.sort(Comparator.comparingLong(r -> ((Rule) r).getOrder() instanceof Number n ? n.longValue() : Long.MAX_VALUE));
		return rules;
	}

	/**
	 * The schedule entries of the project as the member <code>schedules</code>; <code>null</code>
	 * for none.
	 */
	public List<Object> schedules(TLObject project) {
		_project = project;
		List<TLObject> entries = list(project, "schedules");
		if (entries.isEmpty()) {
			return null;
		}
		List<Object> result = new ArrayList<>();
		for (TLObject entry : entries) {
			result.add(schedule(entry, "schedules[" + result.size() + "]"));
		}
		return result;
	}

	// ---- reading -----------------------------------------------------------------------------

	Object get(TLObject obj, String attribute) {
		if (obj == _target) {
			if (attribute.equals(_attribute)) {
				return _value;
			}
			if (_overlay != null) {
				return _overlay.tValueByName(attribute);
			}
		}
		return obj.tValueByName(attribute);
	}

	List<TLObject> list(TLObject obj, String attribute) {
		List<TLObject> result = objects(get(obj, attribute));
		if (_chain != null) {
			for (TLObject draft : _chain) {
				if (draft.tTransient() && obj == draft.tContainer() && attribute.equals(RuleDrafts.reference(draft))
					&& !result.contains(draft)) {
					// The draft of a create dialog (haumacher/ehome #91) is checked at the place it will
					// be added to; the plan of a new timeline with the draft of its timeline (#205).
					result.add(draft);
				}
			}
		}
		return result;
	}

	static List<TLObject> objects(Object value) {
		List<TLObject> result = new ArrayList<>();
		if (value instanceof Collection<?> collection) {
			for (Object element : collection) {
				if (element instanceof TLObject obj && obj.tValid()) {
					result.add(obj);
				}
			}
		} else if (value instanceof TLObject obj) {
			result.add(obj);
		}
		return result;
	}

	String text(TLObject obj, String attribute) {
		return text(get(obj, attribute));
	}

	private static String text(Object value) {
		if (value == null) {
			return null;
		}
		String text = value instanceof ResKey key ? oneLanguage(key) : value.toString();
		return text == null || text.isBlank() ? null : text.trim();
	}

	private boolean flag(TLObject obj, String attribute, boolean fallback) {
		Object value = get(obj, attribute);
		return value instanceof Boolean b ? b.booleanValue() : fallback;
	}

	private String classifier(TLObject obj, String attribute, String fallback) {
		return get(obj, attribute) instanceof TLClassifier c ? c.getName() : fallback;
	}

	/**
	 * The text of a multilingual name in one language: the first application language it has.
	 */
	public static String oneLanguage(ResKey key) {
		if (key instanceof LiteralKey literal) {
			Map<Locale, String> translations = literal.getTranslations();
			for (Locale locale : ResourcesModule.getInstance().getSupportedLocales()) {
				String text = translations.get(locale);
				if (text == null) {
					text = translations.get(new Locale(locale.getLanguage()));
				}
				if (text != null && !text.isBlank()) {
					return text;
				}
			}
			for (String text : translations.values()) {
				if (text != null && !text.isBlank()) {
					return text;
				}
			}
			return null;
		}
		return com.top_logic.util.Resources.getInstance().getString(key, null);
	}

	void source(String path, TLObject obj, String attribute) {
		_sources.put(path, new Source(obj, attribute));
	}

	private boolean full(TLObject obj) {
		return _chain == null || _chain.contains(obj);
	}

	// ---- parsing -----------------------------------------------------------------------------

	private Object expression(TLObject obj, String attribute, String path) {
		source(path, obj, attribute);
		String text = text(obj, attribute);
		if (text == null) {
			return null;
		}
		try {
			return RuleText.parse(text);
		} catch (SyntaxError ex) {
			problem(path, obj, attribute, ex);
			return text;
		}
	}

	private Object value(TLObject obj, String attribute, String path, Type type) {
		source(path, obj, attribute);
		String text = text(obj, attribute);
		if (text == null) {
			return null;
		}
		try {
			return RuleText.parseValue(text, type);
		} catch (SyntaxError ex) {
			problem(path, obj, attribute, ex);
			return text;
		}
	}

	private void problem(String path, TLObject obj, String attribute, SyntaxError ex) {
		_problems.add(new Problem(path, "malformed: " + ex.describe(), new Source(obj, attribute)));
	}

	// ---- rules -------------------------------------------------------------------------------

	private static final Map<String, Object> STUB_REACTION =
		Map.of("triggers", List.of(Map.of("kind", "start")), "actions", List.of());

	private Map<String, Object> rule(TLObject rule, String path) {
		source(path, rule, null);
		Map<String, Object> result = new LinkedHashMap<>();
		source(path + ".id", rule, "identifier");
		result.put("id", orEmpty(text(rule, "identifier")));
		source(path + ".name", rule, "name");
		result.put("name", label(rule, "name", null));
		description(result, rule);
		if (!flag(rule, "enabled", true)) {
			result.put("enabled", Boolean.FALSE);
		}
		if (!flag(rule, "enabledAdjustable", true)) {
			result.put("enabledAdjustable", Boolean.FALSE);
		}

		List<Object> parameters = new ArrayList<>();
		for (TLObject parameter : list(rule, "parameters")) {
			String itemPath = path + ".parameters[" + parameters.size() + "]";
			parameters.add(full(parameter) ? parameter(parameter, itemPath) : parameterStub(parameter));
		}
		if (!parameters.isEmpty()) {
			result.put("parameters", parameters);
		}

		List<Object> timers = new ArrayList<>();
		for (TLObject timer : list(rule, "timers")) {
			String itemPath = path + ".timers[" + timers.size() + "]";
			timers.add(full(timer) ? timer(timer, itemPath) : timerStub(timer));
		}
		// The decision table (haumacher/ehome #249): compiled into a timer and reactions, in a check of
		// a field of the table its field alone, in the definitions the table as such.
		DecisionTables.Compiled table = null;
		for (TLObject decisionTable : list(rule, "decisionTable")) {
			if (_definitions) {
				result.put("decisionTable", decisionTable(decisionTable));
			} else if (_chain == null) {
				Set<String> timerIds = new HashSet<>();
				for (Object timer : timers) {
					timerIds.add(String.valueOf(((Map<?, ?>) timer).get("id")));
				}
				table = new DecisionTables(this, _project).compile(rule, decisionTable, timerIds);
			} else if (_chain.contains(decisionTable)) {
				table = new DecisionTables(this, _project).probe(rule, decisionTable, _target);
			}
		}
		if (table != null && table.timer() != null) {
			source(path + ".timers[" + timers.size() + "]", list(rule, "decisionTable").get(0), "rows");
			timers.add(table.timer());
		}
		if (!timers.isEmpty()) {
			result.put("timers", timers);
		}

		List<Object> states = new ArrayList<>();
		for (TLObject state : list(rule, "states")) {
			states.add(state(state, path + ".states[" + states.size() + "]"));
		}
		if (!states.isEmpty()) {
			result.put("states", states);
		}
		source(path + ".initialState", rule, "initialState");
		if (get(rule, "initialState") instanceof TLObject initial) {
			result.put("initialState", orEmpty(text(initial, "identifier")));
		}

		// The timeline, or the draft of a new one (haumacher/ehome #205).
		for (TLObject timeline : list(rule, "timeline")) {
			result.put("timeline", timeline(timeline, path + ".timeline"));
		}

		List<Object> reactions = new ArrayList<>();
		source(path + ".reactions", rule, "identifier");
		List<TLObject> all = list(rule, "reactions");
		for (TLObject reaction : all) {
			if (_chain == null || _chain.contains(reaction)) {
				reactions.add(reaction(reaction, path + ".reactions[" + reactions.size() + "]"));
			}
		}
		if (table != null) {
			int offset = reactions.size();
			for (DecisionTables.Mark mark : table.marks()) {
				source(path + ".reactions[" + (offset + mark.reaction()) + "]" + mark.suffix(), mark.object(),
					mark.attribute());
			}
			for (DecisionTables.Issue issue : table.issues()) {
				String at = issue.reaction() < 0 || table.reactions().isEmpty() ? path
					: path + ".reactions[" + (offset + issue.reaction()) + "]" + issue.suffix();
				_problems.add(new Problem(at, issue.reason(), new Source(issue.object(), issue.attribute()), issue.message()));
			}
			reactions.addAll(table.reactions());
		}
		if (reactions.isEmpty() && (!all.isEmpty() || (_chain != null && !list(rule, "decisionTable").isEmpty()))) {
			reactions.add(STUB_REACTION);
		}
		result.put("reactions", reactions);
		return result;
	}

	/**
	 * The member <code>decisionTable</code> of a rule in the definitions of the assistant: the
	 * inputs (label, expression, value while unknown, description), the outputs (datapoint, label),
	 * the rows with their conditions and values as texts in the order of the inputs and outputs (""
	 * for an empty cell) and their descriptions.
	 */
	private Map<String, Object> decisionTable(TLObject table) {
		Map<String, Object> result = new LinkedHashMap<>();
		List<TLObject> inputs = list(table, "inputs");
		List<TLObject> outputs = list(table, "outputs");
		List<Object> inputJson = new ArrayList<>();
		for (TLObject input : inputs) {
			Map<String, Object> json = new LinkedHashMap<>();
			Object label = label(input, "label", null);
			if (!"".equals(label)) {
				json.put("label", label);
			}
			json.put("expression", orEmpty(text(input, "expression")));
			put(json, "unknownValue", text(input, "unknownValue"));
			put(json, "description", text(input, "description"));
			inputJson.add(json);
		}
		result.put("inputs", inputJson);
		List<Object> outputJson = new ArrayList<>();
		for (TLObject output : outputs) {
			Map<String, Object> json = new LinkedHashMap<>();
			json.put("datapoint", orEmpty(reference(output, "datapoint")));
			Object label = label(output, "label", null);
			if (!"".equals(label)) {
				json.put("label", label);
			}
			outputJson.add(json);
		}
		result.put("outputs", outputJson);
		List<Object> rows = new ArrayList<>();
		for (TLObject row : list(table, "rows")) {
			Map<String, Object> json = new LinkedHashMap<>();
			List<Object> conditions = new ArrayList<>();
			for (TLObject input : inputs) {
				conditions.add(orEmpty(DecisionTables.cellText(row, input)));
			}
			json.put("conditions", conditions);
			List<Object> values = new ArrayList<>();
			for (TLObject output : outputs) {
				values.add(orEmpty(DecisionTables.cellText(row, output)));
			}
			json.put("values", values);
			put(json, "description", text(row, "description"));
			rows.add(json);
		}
		result.put("rows", rows);
		return result;
	}

	/**
	 * A label of the image (spec/rules.md 2.2) from a multilingual text: a plain string when every
	 * application language has the same text (or the text has only one), else the map of the
	 * languages to their texts, in the order of the application languages; the text of the fallback
	 * attribute (a label in one language of a project authored before labels were multilingual) while
	 * the attribute is empty; "" for none.
	 */
	private Object label(TLObject obj, String attribute, String fallback) {
		Object value = get(obj, attribute);
		if (value instanceof LiteralKey literal) {
			Map<String, String> texts = new LinkedHashMap<>();
			Map<Locale, String> translations = literal.getTranslations();
			for (Locale locale : ResourcesModule.getInstance().getSupportedLocales()) {
				String text = translations.get(locale);
				if (text == null) {
					text = translations.get(new Locale(locale.getLanguage()));
				}
				if (text != null && !text.isBlank()) {
					texts.putIfAbsent(locale.getLanguage(), text);
				}
			}
			if (texts.size() > 1 && new HashSet<>(texts.values()).size() > 1) {
				return texts;
			}
			if (!texts.isEmpty()) {
				return texts.values().iterator().next();
			}
		} else if (value != null && !value.toString().isBlank()) {
			return text(value);
		}
		return fallback == null ? "" : orEmpty(text(obj, fallback));
	}

	private static String orEmpty(String text) {
		return text == null ? "" : text;
	}

	private Map<String, Object> parameter(TLObject parameter, String path) {
		source(path, parameter, null);
		Map<String, Object> result = new LinkedHashMap<>();
		source(path + ".id", parameter, "identifier");
		result.put("id", orEmpty(text(parameter, "identifier")));
		source(path + ".label", parameter, "title");
		Object label = label(parameter, "title", "label");
		// A parameter without title is shown by its id, as the controller shows a datapoint without a
		// name; the deployment warns of it (haumacher/ehome #114).
		result.put("label", "".equals(label) ? result.get("id") : label);
		String typeName = classifier(parameter, "type", "real");
		source(path + ".type", parameter, "type");
		result.put("type", typeName);
		Type type = Type.fromName(typeName);
		Object value = value(parameter, "default", path + ".default", type);
		if (value != null) {
			result.put("default", value);
		}
		for (String bound : new String[] { "min", "max" }) {
			Object limit = value(parameter, bound, path + "." + bound, type);
			if (limit != null) {
				result.put(bound, limit);
			}
		}
		source(path + ".step", parameter, "step");
		String step = text(parameter, "step");
		if (step != null) {
			result.put("step", step(parameter, step, type, path + ".step"));
		}
		source(path + ".unit", parameter, "unit");
		String unit = text(parameter, "unit");
		if (unit != null) {
			result.put("unit", unit);
		}
		source(path + ".choices", parameter, "choices");
		List<Object> choices = new ArrayList<>();
		for (TLObject choice : list(parameter, "choices")) {
			String choicePath = path + ".choices[" + choices.size() + "]";
			source(choicePath, choice, null);
			Map<String, Object> item = new LinkedHashMap<>();
			Object choiceValue = value(choice, "value", choicePath + ".value", type);
			item.put("value", choiceValue == null ? "" : choiceValue);
			source(choicePath + ".label", choice, "title");
			item.put("label", label(choice, "title", "label"));
			choices.add(item);
		}
		if (!choices.isEmpty()) {
			result.put("choices", choices);
		}
		if (!flag(parameter, "adjustable", true)) {
			result.put("adjustable", Boolean.FALSE);
		}
		return result;
	}

	private Object step(TLObject parameter, String text, Type type, String path) {
		try {
			if (type == Type.DURATION) {
				return RuleText.parseValue(text, Type.DURATION);
			}
			Map<String, Object> node = RuleText.parse(text);
			if ("literal".equals(node.get("kind")) && node.get("value") instanceof Number number) {
				return number;
			}
			throw new SyntaxError("a number expected", 0);
		} catch (SyntaxError ex) {
			problem(path, parameter, "step", ex);
			return text;
		}
	}

	private Map<String, Object> parameterStub(TLObject parameter) {
		String typeName = classifier(parameter, "type", "real");
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", orEmpty(text(parameter, "identifier")));
		result.put("label", "x");
		result.put("type", typeName);
		result.put("default", stubValue(typeName));
		return result;
	}

	/**
	 * A value of the given parameter type the loader accepts.
	 */
	static Object stubValue(String type) {
		switch (type) {
			case "boolean":
				return Boolean.FALSE;
			case "string":
				return "";
			case "timeOfDay":
				return Map.of("hour", Long.valueOf(0), "minute", Long.valueOf(0), "second", Long.valueOf(0));
			case "color":
				return Map.of("red", Long.valueOf(0), "green", Long.valueOf(0), "blue", Long.valueOf(0));
			default:
				return Long.valueOf(0);
		}
	}

	private Map<String, Object> timer(TLObject timer, String path) {
		source(path, timer, null);
		Map<String, Object> result = new LinkedHashMap<>();
		source(path + ".id", timer, "identifier");
		result.put("id", orEmpty(text(timer, "identifier")));
		Object duration = expression(timer, "duration", path + ".duration");
		if (duration != null) {
			result.put("duration", duration);
		}
		description(result, timer);
		return result;
	}

	private Map<String, Object> timerStub(TLObject timer) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", orEmpty(text(timer, "identifier")));
		result.put("duration", RuleText.literal("duration", Long.valueOf(100)));
		return result;
	}

	/**
	 * The member <code>description</code> of a rule, a timer or a state: for people, ignored by the
	 * controller (homecontrol <code>spec/rules.md</code> 2); not in the check of drafts.
	 */
	private void description(Map<String, Object> result, TLObject obj) {
		String description = text(obj, "description");
		if (description != null && _chain == null) {
			result.put("description", description);
		}
	}

	private Map<String, Object> state(TLObject state, String path) {
		source(path, state, null);
		Map<String, Object> result = new LinkedHashMap<>();
		source(path + ".id", state, "identifier");
		result.put("id", orEmpty(text(state, "identifier")));
		source(path + ".label", state, "label");
		Object label = label(state, "label", null);
		if (!"".equals(label)) {
			// Schema 1.7 (homecontrol spec/rules.md 2.6): the label of the state on the controller.
			result.put("label", label);
		}
		description(result, state);
		for (String member : new String[] { "entry", "exit" }) {
			List<Object> actions = actions(state, member, path + "." + member);
			if (!actions.isEmpty()) {
				result.put(member, actions);
			}
		}
		return result;
	}

	/**
	 * The member <code>timeline</code> of a rule (homecontrol <code>spec/rules.md</code> 2.8, schema
	 * 1.7): <code>adjustable</code> (always written), the plans with their points, the assignments of
	 * the plans' weekdays (haumacher/ehome #251). Where days have no plan, an empty plan (a day without
	 * switching) is added as the default assignment; where every day has a plan, the plan holding
	 * Monday is the default (a plan with points before an empty one, so the default is no empty plan
	 * the import would drop) and the others are written with their days. A plan without days is
	 * written without assignment. A refusal of the timeline as a whole is shown at its field
	 * <code>adjustable</code>, one of the points of a plan as a whole at the plan's id, one of an
	 * assignment at the plan's weekdays.
	 */
	private Map<String, Object> timeline(TLObject timeline, String path) {
		source(path, timeline, "adjustable");
		source(path + ".plans", timeline, "adjustable");
		source(path + ".assignments", timeline, "adjustable");
		source(path + ".adjustable", timeline, "adjustable");
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("adjustable", Boolean.valueOf(flag(timeline, "adjustable", true)));
		List<TLObject> own = list(timeline, "plans");
		TLObject[] planOf = planOfDay(own);
		List<Object> plans = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (TLObject plan : own) {
			String planPath = path + ".plans[" + plans.size() + "]";
			source(planPath, plan, null);
			Map<String, Object> json = new LinkedHashMap<>();
			source(planPath + ".id", plan, "identifier");
			json.put("id", orEmpty(text(plan, "identifier")));
			ids.add((String) json.get("id"));
			source(planPath + ".label", plan, "label");
			json.put("label", label(plan, "label", null));
			source(planPath + ".points", plan, "identifier");
			List<Object> points = new ArrayList<>();
			for (TLObject point : list(plan, "points")) {
				points.add(point(point, planPath + ".points[" + points.size() + "]"));
			}
			json.put("points", points);
			plans.add(json);
		}
		TLObject defaultPlan = null;
		String defaultId;
		if (java.util.Arrays.asList(planOf).subList(1, 8).contains(null)) {
			// The days without plan: an empty plan, the default.
			defaultId = NO_SWITCHING_ID;
			for (int n = 1; ids.contains(defaultId); n++) {
				defaultId = NO_SWITCHING_ID + n;
			}
			String planPath = path + ".plans[" + plans.size() + "]";
			source(planPath, timeline, "adjustable");
			Map<String, Object> json = new LinkedHashMap<>();
			json.put("id", defaultId);
			json.put("label", texts(I18NConstants.TIMELINE_NO_SWITCHING));
			json.put("points", new ArrayList<>());
			plans.add(json);
			if (own.size() >= de.haumacher.ehome.rules.RuleSet.MAX_PLANS) {
				_overfull.put(path + ".plans", Integer.valueOf(own.size()));
			}
		} else {
			defaultPlan = planOf[1];
			for (int day = 1; day <= 7 && list(defaultPlan, "points").isEmpty(); day++) {
				if (!list(planOf[day], "points").isEmpty()) {
					defaultPlan = planOf[day];
				}
			}
			defaultId = orEmpty(text(defaultPlan, "identifier"));
		}
		result.put("plans", plans);
		List<Object> assignments = new ArrayList<>();
		String defaultPath = path + ".assignments[0]";
		if (defaultPlan != null) {
			source(defaultPath, defaultPlan, "days");
			source(defaultPath + ".plan", defaultPlan, "identifier");
		} else {
			source(defaultPath, timeline, "adjustable");
		}
		Map<String, Object> defaultJson = new LinkedHashMap<>();
		defaultJson.put("plan", defaultId);
		assignments.add(defaultJson);
		for (TLObject plan : own) {
			if (plan == defaultPlan) {
				continue;
			}
			List<Object> days = new ArrayList<>();
			for (int day = 1; day <= 7; day++) {
				if (planOf[day] == plan) {
					days.add(Long.valueOf(day));
				}
			}
			if (days.isEmpty()) {
				continue;
			}
			String assignmentPath = path + ".assignments[" + assignments.size() + "]";
			source(assignmentPath, plan, "days");
			source(assignmentPath + ".days", plan, "days");
			source(assignmentPath + ".plan", plan, "identifier");
			Map<String, Object> json = new LinkedHashMap<>();
			json.put("days", days);
			json.put("plan", orEmpty(text(plan, "identifier")));
			assignments.add(json);
		}
		result.put("assignments", assignments);
		return result;
	}

	/** The id of the empty plan of the days without plan, made unique among the plans' ids. */
	private static final String NO_SWITCHING_ID = "none";

	/**
	 * The plan of each weekday (index 1 Monday .. 7 Sunday), <code>null</code> for a day without
	 * plan. A day two plans name (in a form or a create dialog before the commit takes it from the
	 * other, {@link PlanDays}) belongs to the plan edited.
	 */
	private TLObject[] planOfDay(List<TLObject> plans) {
		TLObject[] result = new TLObject[8];
		List<TLObject> ordered = new ArrayList<>();
		for (TLObject plan : plans) {
			if (plan == _target || plan.tTransient()) {
				ordered.add(plan);
			}
		}
		for (TLObject plan : plans) {
			if (!ordered.contains(plan)) {
				ordered.add(plan);
			}
		}
		for (TLObject plan : ordered) {
			for (Object day : objects(get(plan, "days"))) {
				if (day instanceof TLClassifier classifier) {
					for (int i = 0; i < WEEKDAYS.length; i++) {
						if (WEEKDAYS[i].equals(classifier.getName()) && result[i + 1] == null) {
							result[i + 1] = plan;
						}
					}
				}
			}
		}
		return result;
	}

	/**
	 * The texts of the key in the supported languages, as a label of the image: one text if they are
	 * the same.
	 */
	private static Object texts(ResKey key) {
		Map<String, String> texts = new LinkedHashMap<>();
		for (Locale locale : ResourcesModule.getInstance().getSupportedLocales()) {
			texts.putIfAbsent(locale.getLanguage(), com.top_logic.util.Resources.getInstance(locale).getString(key));
		}
		if (texts.size() > 1 && new HashSet<>(texts.values()).size() > 1) {
			return texts;
		}
		return texts.values().iterator().next();
	}

	/** A switching point of a day plan: a clock point or a sun point, and its state. */
	private Map<String, Object> point(TLObject point, String path) {
		source(path, point, null);
		Map<String, Object> result = new LinkedHashMap<>();
		put(result, "time", value(point, "time", path + ".time", Type.TIME_OF_DAY));
		source(path + ".sun", point, "sun");
		if (get(point, "sun") instanceof TLClassifier sun) {
			result.put("sun", sun.getName());
		}
		put(result, "offset", value(point, "offset", path + ".offset", Type.DURATION));
		put(result, "notBefore", value(point, "notBefore", path + ".notBefore", Type.TIME_OF_DAY));
		put(result, "notAfter", value(point, "notAfter", path + ".notAfter", Type.TIME_OF_DAY));
		source(path + ".state", point, "state");
		if (get(point, "state") instanceof TLObject state && state.tValid()) {
			result.put("state", orEmpty(text(state, "identifier")));
		}
		return result;
	}

	private List<Object> actions(TLObject owner, String member, String path) {
		List<Object> result = new ArrayList<>();
		for (TLObject action : list(owner, member)) {
			if (_chain == null || _chain.contains(action)) {
				result.add(action(action, path + "[" + result.size() + "]"));
			}
		}
		return result;
	}

	private Map<String, Object> reaction(TLObject reaction, String path) {
		source(path, reaction, null);
		boolean whole = _chain == null || reaction == _target;
		Map<String, Object> result = new LinkedHashMap<>();
		List<Object> triggers = new ArrayList<>();
		List<TLObject> allTriggers = list(reaction, "triggers");
		for (TLObject trigger : allTriggers) {
			if (_chain == null || _chain.contains(trigger)) {
				triggers.add(trigger(trigger, path + ".triggers[" + triggers.size() + "]"));
			}
		}
		if (triggers.isEmpty() && !allTriggers.isEmpty()) {
			triggers.add(Map.of("kind", "start"));
		}
		source(path + ".triggers", reaction, "condition");
		result.put("triggers", triggers);
		if (whole) {
			Object condition = expression(reaction, "condition", path + ".condition");
			if (condition != null) {
				result.put("condition", condition);
			}
		}
		result.put("actions", actions(reaction, "actions", path + ".actions"));
		List<Object> elseActions = actions(reaction, "elseActions", path + ".elseActions");
		if (!elseActions.isEmpty() || (whole && _chain != null && !list(reaction, "elseActions").isEmpty())) {
			result.put("elseActions", elseActions);
		}
		if (whole) {
			source(path + ".from", reaction, "from");
			List<Object> from = new ArrayList<>();
			for (TLObject state : list(reaction, "from")) {
				from.add(orEmpty(text(state, "identifier")));
			}
			if (!from.isEmpty()) {
				result.put("from", from);
			}
			source(path + ".to", reaction, "to");
			if (get(reaction, "to") instanceof TLObject to) {
				result.put("to", orEmpty(text(to, "identifier")));
			}
		}
		return result;
	}

	/**
	 * The kind of a trigger, an action or a schedule entry in the image, by its type.
	 */
	public static String kind(TLObject obj) {
		switch (obj.tType().getName()) {
			case "DatapointTrigger":
				return "datapoint";
			case "MatchTrigger":
				return "match";
			case "ScheduleTrigger":
				return "schedule";
			case "TimerTrigger":
				return "timer";
			case "StartTrigger":
				return "start";
			case "ParameterTrigger":
				return "parameter";
			case "SilenceTrigger":
				return "silence";
			case "ReadAction":
				return "read";
			case "WriteAction":
				return "write";
			case "StartTimerAction":
				return "startTimer";
			case "RestartTimerAction":
				return "restartTimer";
			case "CancelTimerAction":
				return "cancelTimer";
			case "SetParameterAction":
				return "setParameter";
			case "LogAction":
				return "log";
			case "WeeklySchedule":
				return "weekly";
			case "YearlySchedule":
				return "yearly";
			case "DatesSchedule":
				return "dates";
			case "AstroSchedule":
				return "astro";
			case "IntervalSchedule":
				return "interval";
			case "OnceSchedule":
				return "once";
			default:
				return obj.tType().getName();
		}
	}

	private void id(Map<String, Object> result, TLObject obj, String member, String attribute, String path) {
		source(path + "." + member, obj, attribute);
		result.put(member, orEmpty(RuleReferences.ATTRIBUTES.contains(attribute) ? reference(obj, attribute) : text(obj, attribute)));
	}

	/**
	 * The id the image names the target of the reference by (haumacher/ehome #90), <code>null</code>
	 * for none.
	 */
	String reference(TLObject obj, String attribute) {
		return RuleReferences.id(_project, get(obj, attribute), attribute);
	}

	private Map<String, Object> trigger(TLObject trigger, String path) {
		source(path, trigger, null);
		Map<String, Object> result = new LinkedHashMap<>();
		String kind = kind(trigger);
		result.put("kind", kind);
		switch (kind) {
			case "datapoint": {
				id(result, trigger, "datapoint", "datapoint", path);
				String on = classifier(trigger, "on", "change");
				if (!on.equals("change")) {
					result.put("on", on);
				}
				String origin = classifier(trigger, "origin", "any");
				if (!origin.equals("any")) {
					result.put("origin", origin);
				}
				break;
			}
			case "match": {
				Object condition = expression(trigger, "condition", path + ".condition");
				if (condition != null) {
					result.put("condition", condition);
				}
				break;
			}
			case "schedule":
				id(result, trigger, "schedule", "schedule", path);
				break;
			case "timer":
				id(result, trigger, "timer", "timer", path);
				break;
			case "parameter":
				id(result, trigger, "parameter", "parameter", path);
				break;
			case "silence": {
				id(result, trigger, "datapoint", "datapoint", path);
				Object after = expression(trigger, "after", path + ".after");
				if (after != null) {
					result.put("after", after);
				}
				break;
			}
			case "start": {
				List<Object> reasons = new ArrayList<>();
				String[][] flags = { { "onBoot", "boot" }, { "onImage", "image" }, { "onEnable", "enable" } };
				for (String[] flag : flags) {
					if (flag(trigger, flag[0], true)) {
						reasons.add(flag[1]);
					}
				}
				source(path + ".reasons", trigger, "onBoot");
				if (reasons.size() < flags.length) {
					result.put("reasons", reasons);
				}
				break;
			}
			default:
				break;
		}
		return result;
	}

	private Map<String, Object> action(TLObject action, String path) {
		source(path, action, null);
		Map<String, Object> result = new LinkedHashMap<>();
		String kind = kind(action);
		result.put("kind", kind);
		switch (kind) {
			case "write": {
				id(result, action, "datapoint", "datapoint", path);
				Object value = expression(action, "value", path + ".value");
				if (value != null) {
					result.put("value", value);
				}
				if (flag(action, "onlyOnChange", false)) {
					result.put("onlyOnChange", Boolean.TRUE);
				}
				break;
			}
			case "startTimer":
			case "restartTimer": {
				id(result, action, "timer", "timer", path);
				Object duration = expression(action, "duration", path + ".duration");
				if (duration != null) {
					result.put("duration", duration);
				}
				break;
			}
			case "cancelTimer":
				id(result, action, "timer", "timer", path);
				break;
			case "read":
				id(result, action, "datapoint", "datapoint", path);
				break;
			case "setParameter": {
				id(result, action, "parameter", "parameter", path);
				Object value = expression(action, "value", path + ".value");
				if (value != null) {
					result.put("value", value);
				}
				break;
			}
			case "log": {
				result.put("level", classifier(action, "level", "info"));
				source(path + ".message", action, "message");
				String text = text(action, "message");
				List<Object> message = List.of();
				if (text != null) {
					try {
						message = RuleText.parseMessage(text);
					} catch (SyntaxError ex) {
						problem(path + ".message", action, "message", ex);
						message = List.of(text);
					}
				}
				result.put("message", message);
				break;
			}
			default:
				break;
		}
		return result;
	}

	// ---- schedules ---------------------------------------------------------------------------

	private static final String[] WEEKDAYS =
		{ "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday" };

	private Map<String, Object> schedule(TLObject entry, String path) {
		source(path, entry, null);
		Map<String, Object> result = new LinkedHashMap<>();
		id(result, entry, "id", "identifier", path);
		id(result, entry, "label", "label", path);
		String kind = kind(entry);
		result.put("kind", kind);
		if (!flag(entry, "enabled", true)) {
			result.put("enabled", Boolean.FALSE);
		}
		if (!flag(entry, "enabledAdjustable", true)) {
			result.put("enabledAdjustable", Boolean.FALSE);
		}
		String missed = classifier(entry, "missed", "skip");
		if (!missed.equals("skip")) {
			result.put("missed", missed);
		}
		source(path + ".output", entry, "output");
		String output = reference(entry, "output");
		if (output != null) {
			result.put("output", output);
		}
		switch (kind) {
			case "weekly":
				days(result, entry, path);
				put(result, "time", value(entry, "time", path + ".time", Type.TIME_OF_DAY));
				break;
			case "yearly":
				source(path + ".month", entry, "month");
				result.put("month", get(entry, "month") instanceof Number m ? Long.valueOf(m.longValue()) : Long.valueOf(0));
				source(path + ".day", entry, "day");
				result.put("day", get(entry, "day") instanceof Number d ? Long.valueOf(d.longValue()) : Long.valueOf(0));
				put(result, "time", value(entry, "time", path + ".time", Type.TIME_OF_DAY));
				break;
			case "dates":
				put(result, "dates", dates(entry, path + ".dates"));
				put(result, "time", value(entry, "time", path + ".time", Type.TIME_OF_DAY));
				break;
			case "astro":
				source(path + ".sun", entry, "sun");
				result.put("sun", classifier(entry, "sun", "sunset"));
				put(result, "offset", value(entry, "offset", path + ".offset", Type.DURATION));
				put(result, "notBefore", value(entry, "notBefore", path + ".notBefore", Type.TIME_OF_DAY));
				put(result, "notAfter", value(entry, "notAfter", path + ".notAfter", Type.TIME_OF_DAY));
				days(result, entry, path);
				break;
			case "interval":
				days(result, entry, path);
				put(result, "every", value(entry, "every", path + ".every", Type.DURATION));
				put(result, "from", value(entry, "from", path + ".from", Type.TIME_OF_DAY));
				put(result, "until", value(entry, "until", path + ".until", Type.TIME_OF_DAY));
				break;
			case "once":
				put(result, "at", value(entry, "at", path + ".at", Type.DATE_TIME));
				break;
			default:
				break;
		}
		adjustable(result, entry, kind, path);
		return result;
	}

	/** The members each kind may declare adjustable (spec/schedules.md 2.1), in the controller's member order. */
	private static final Map<String, List<String>> ADJUSTABLE = Map.of(
		"weekly", List.of("time", "days"),
		"yearly", List.of("time"),
		"dates", List.of("time"),
		"astro", List.of("offset", "notBefore", "notAfter", "days"),
		"interval", List.of("every", "from", "until", "days"),
		"once", List.of("at"));

	/**
	 * The members <code>adjustable</code> and <code>bounds</code> of a schedule entry (homecontrol #58):
	 * the members whose <code>&lt;member&gt;Adjustable</code> is set, and for each member with a bound
	 * field (<code>&lt;member&gt;Min</code>, <code>Max</code>, <code>Step</code>) its bounds, a step of a
	 * time in seconds, of a duration in milliseconds. A bound of a member that is not adjustable is
	 * written too: the loader refuses it, shown at its field.
	 */
	private void adjustable(Map<String, Object> result, TLObject entry, String kind, String path) {
		List<String> members = ADJUSTABLE.get(kind);
		if (members == null) {
			return;
		}
		List<Object> adjustable = new ArrayList<>();
		String flagged = null;
		String unsetClamp = null;
		for (String member : members) {
			if (flag(entry, member + "Adjustable", false)) {
				source(path + ".adjustable[" + adjustable.size() + "]", entry, member + "Adjustable");
				adjustable.add(member);
				if (flagged == null) {
					flagged = member + "Adjustable";
				}
				if (unsetClamp == null && (member.equals("notBefore") || member.equals("notAfter"))
					&& text(entry, member) == null) {
					unsetClamp = member + "Adjustable";
				}
			}
		}
		if (!adjustable.isEmpty()) {
			source(path + ".adjustable", entry, unsetClamp != null ? unsetClamp : flagged);
			result.put("adjustable", adjustable);
		}
		Map<String, Object> bounds = new LinkedHashMap<>();
		String culprit = null;
		for (String member : members) {
			if (member.equals("days")) {
				continue;
			}
			Type type = member.equals("at") ? Type.DATE_TIME
				: member.equals("offset") || member.equals("every") ? Type.DURATION : Type.TIME_OF_DAY;
			String at = path + ".bounds." + member;
			Map<String, Object> bound = new LinkedHashMap<>();
			put(bound, "min", value(entry, member + "Min", at + ".min", type));
			put(bound, "max", value(entry, member + "Max", at + ".max", type));
			if (!member.equals("at")) {
				Object step = value(entry, member + "Step", at + ".step", Type.DURATION);
				if (step instanceof Long ms && type == Type.TIME_OF_DAY) {
					// A step of a time is in seconds; a fraction is refused by the loader.
					step = ms.longValue() % 1000 == 0 ? (Object) Long.valueOf(ms.longValue() / 1000)
						: (Object) Double.valueOf(ms.longValue() / 1000.0);
				}
				put(bound, "step", step);
			}
			if (bound.isEmpty()) {
				continue;
			}
			source(at, entry, member + "Min");
			bounds.put(member, bound);
			if (culprit == null && !fits(member, result.get(member), bound)) {
				culprit = member;
			}
		}
		if (!bounds.isEmpty()) {
			// A refusal of the bounds as a whole (the image's value outside them) is shown at the value.
			source(path + ".bounds", entry, culprit != null ? culprit : bounds.keySet().iterator().next() + "Min");
			result.put("bounds", bounds);
		}
	}

	/** Whether the image's value of the member lies within the written bounds (as far as they can be read). */
	private static boolean fits(String name, Object value, Map<String, Object> bound) {
		Schedule.Member member = Schedule.Member.fromName(name);
		Long scalar = member.scalar(value);
		if (scalar == null) {
			return true;
		}
		Long min = bound.containsKey("min") ? member.scalar(bound.get("min")) : Long.valueOf(member.rangeMin());
		Long max = bound.containsKey("max") ? member.scalar(bound.get("max")) : Long.valueOf(member.rangeMax());
		long step = 0;
		if (bound.get("step") instanceof Long n) {
			step = member.isTime() ? n.longValue() : n.longValue() / 1000;
		}
		return (min == null || scalar.longValue() >= min.longValue()) && (max == null || scalar.longValue() <= max.longValue())
			&& (step <= 0 || scalar.longValue() % step == 0);
	}

	private static void put(Map<String, Object> result, String member, Object value) {
		if (value != null) {
			result.put(member, value);
		}
	}

	private void days(Map<String, Object> result, TLObject entry, String path) {
		source(path + ".days", entry, "days");
		Set<Integer> days = new java.util.TreeSet<>();
		for (Object day : objects(get(entry, "days"))) {
			if (day instanceof TLClassifier classifier) {
				for (int i = 0; i < WEEKDAYS.length; i++) {
					if (WEEKDAYS[i].equals(classifier.getName())) {
						days.add(Integer.valueOf(i + 1));
					}
				}
			}
		}
		if (!days.isEmpty() && days.size() < WEEKDAYS.length) {
			List<Object> list = new ArrayList<>();
			for (Integer day : days) {
				list.add(Long.valueOf(day.longValue()));
			}
			result.put("days", list);
		}
	}

	/**
	 * The classifier names of the days 1 (Monday) .. 7 (Sunday).
	 */
	static String weekday(int day) {
		return WEEKDAYS[day - 1];
	}

	private Object dates(TLObject entry, String path) {
		source(path, entry, "dates");
		String text = text(entry, "dates");
		if (text == null) {
			return null;
		}
		List<Object> result = new ArrayList<>();
		int offset = 0;
		for (String part : text.split("[,;\\s]", -1)) {
			if (!part.isEmpty()) {
				try {
					result.add(RuleText.parseValue(part, Type.DATE));
				} catch (SyntaxError ex) {
					problem(path, entry, "dates", new SyntaxError(ex.getMessage(), offset + ex.getOffset()));
					return text;
				}
			}
			offset += part.length() + 1;
		}
		return result;
	}

	// ---- the check of a field ----------------------------------------------------------------

	/**
	 * Why the value of a field of a rule or schedule entry is refused, as the controller would refuse
	 * it, as the message for the user; <code>null</code> if it is not.
	 *
	 * @param obj
	 *        The object the field belongs to: a rule, a part of a rule, a schedule entry; in a form the
	 *        form's object, whose entered values are read.
	 * @param attribute
	 *        The name of the field's attribute.
	 * @param value
	 *        The value of the field.
	 * @param syntax
	 *        <code>true</code> for the syntax of the field's text, <code>false</code> for what the
	 *        loader refuses (not reported for a text that does not parse).
	 */
	public static ResKey fieldProblem(Object obj, String attribute, Object value, boolean syntax) {
		TLObject stored;
		TLObject overlay = null;
		if (obj instanceof TLFormObjectBase form) {
			stored = form.getEditedObject();
			overlay = form;
		} else if (obj instanceof TLObject object) {
			stored = object;
		} else {
			return null;
		}
		if (stored == null || !stored.tValid()) {
			return null;
		}
		TLObject project = RuntimeFunctions.project(stored);
		if (project == null) {
			return null;
		}
		RuleExport export = new RuleExport();
		export._project = project;
		export._target = stored;
		export._overlay = overlay;
		export._attribute = attribute;
		export._value = value;
		export._chain = new HashSet<>();
		TLObject rule = null;
		TLObject entry = null;
		for (TLObject node = stored; node != null; node = node.tContainer()) {
			export._chain.add(node);
			String type = node.tType().getName();
			if (type.equals("Rule")) {
				rule = node;
			} else if (node.tType().getModule().getName().equals("ehome.runtime") && type.endsWith("Schedule")) {
				entry = node;
			}
		}
		Source field = new Source(stored, attribute);
		if (rule != null) {
			return export.checkRule(project, rule, field, syntax);
		}
		if (entry != null) {
			return export.checkSchedules(project, field, syntax);
		}
		return null;
	}

	/**
	 * Why the text cannot be the id of the given rule parameter, an error of its input
	 * (haumacher/ehome #110): not 1..24 characters of <code>A-Z a-z 0-9 _ -</code>, a keyword,
	 * <code>enabled</code> (the enable switch) or the id of another parameter of the rule;
	 * <code>null</code> if it can (or is empty, which the mandatory field refuses).
	 *
	 * @param value
	 *        The id entered.
	 * @param obj
	 *        The parameter, in a form the form's object (in the create dialog a draft whose container
	 *        is the rule).
	 */
	public static ResKey parameterIdProblem(Object value, Object obj) {
		if (value == null || value.toString().isBlank()) {
			return null;
		}
		String id = value.toString().trim();
		if (!RuleLoader.parameterIdCharacters(id)) {
			return de.haumacher.ehome.rules.I18NConstants.RULE_PARAMETER_ID_INVALID__ID.fill(id);
		}
		if (RuleLoader.keyword(id)) {
			return de.haumacher.ehome.rules.I18NConstants.RULE_PARAMETER_ID_KEYWORD__ID.fill(id);
		}
		if (id.equals("enabled")) {
			return de.haumacher.ehome.rules.I18NConstants.RULE_PARAMETER_ID_ENABLED;
		}
		TLObject self = obj instanceof TLFormObjectBase form ? form.getEditedObject() : obj instanceof TLObject o ? o : null;
		TLObject rule = self == null || !self.tValid() ? null : self.tContainer();
		if (rule != null) {
			for (TLObject other : objects(((Rule) rule).getParameters())) {
				if (other != self && id.equals(text(((RuleParameter) other).getIdentifier()))) {
					return de.haumacher.ehome.rules.I18NConstants.RULE_PARAMETER_ID_TWICE__ID.fill(id);
				}
			}
		}
		return null;
	}

	private String syntaxProblem(Source field) {
		for (Problem problem : _problems) {
			if (problem.source().equals(field)) {
				return problem.reason();
			}
		}
		return null;
	}

	/**
	 * The message about the syntax problem of the field, <code>null</code> for none.
	 */
	private static ResKey syntaxMessage(String problem) {
		return problem == null ? null : I18NConstants.RULE_SYNTAX__REASON.fill(problem.replaceFirst("^malformed: ", ""));
	}

	private ResKey checkRule(TLObject project, TLObject rule, Source field, boolean syntax) {
		List<Object> rules = new ArrayList<>();
		String ruleId = text(rule, "identifier");
		Set<String> ids = new HashSet<>();
		for (TLObject other : objects(((Project) project).getRules())) {
			String id = text(other, "identifier");
			if (other != rule && id != null && RuleLoader.validRuleId(id) && ids.add(id)) {
				rules.add(ruleStub(other, id));
			}
		}
		Map<String, Object> focused = rule(rule, "rules[" + rules.size() + "]");
		rules.add(focused);
		String problem = syntaxProblem(field);
		if (syntax || problem != null) {
			return syntax ? syntaxMessage(problem) : null;
		}
		if (ruleId == null) {
			return null;
		}
		ImageValidator.Directory directory = directory(project);
		Set<String> schedules = new HashSet<>();
		for (TLObject entry : objects(((Project) project).getSchedules())) {
			String id = text(entry, "identifier");
			if (id != null) {
				schedules.add(id);
			}
		}
		RuleLoader.ScheduleDirectory scheduleDirectory = new RuleLoader.ScheduleDirectory() {
			@Override
			public boolean hasSchedule(String id) {
				return schedules.contains(id);
			}

			@Override
			public boolean ownsOutput(String datapoint) {
				return directory.ownsOutput(datapoint);
			}

			@Override
			public boolean technologyReads(String datapoint) {
				return directory.technologyReads(datapoint);
			}
		};
		List<Object> isolated = mutable(rules);
		for (int attempt = 0; attempt < MAX_ISOLATION; attempt++) {
			try {
				RuleLoader.load(isolated, directory, scheduleDirectory);
				return null;
			} catch (LoadException ex) {
				RuleLoader.Refusal refusal = ex.getRefusal();
				Source source = sourceAt(refusal.path(), refusal.text());
				if (field.equals(source) && _overfull.containsKey(refusal.path())) {
					// The empty plan of the days without plan is the one too many (haumacher/ehome #251).
					return I18NConstants.RULE_REFUSED__REASON.fill(I18NConstants.TIMELINE_PLANS_WITH_UNPLANNED_DAYS__COUNT_MAX
						.fill(_overfull.get(refusal.path()), Integer.valueOf(de.haumacher.ehome.rules.RuleSet.MAX_PLANS)));
				}
				if (field.equals(source)) {
					// The datapoints by their names (haumacher/ehome #118).
					return I18NConstants.RULE_REFUSED__REASON.fill(DatapointNames.of(project).names(refusal.message()));
				}
				// The loader stops at its first refusal; one of another field must not hide the
				// field's own (haumacher/ehome #60): that field is neutralized and the rule loaded
				// again.
				if (source != null && neutralizeTimeline(isolated, refusal.path(), field)) {
					continue;
				}
				String member = memberPath(refusal.path());
				if (source == null || member == null || !neutralize(isolated, member)) {
					// The field's check depends on the refused field.
					return null;
				}
			}
		}
		return null;
	}

	/** How often a field's check neutralizes a refused field of another before it gives up. */
	private static final int MAX_ISOLATION = 16;

	/** The prefix of the ids a neutralized declaration gets. */
	private static final String ISOLATED = "_isolated";

	private int _isolatedIds;

	/**
	 * A copy of the JSON whose objects and arrays can be changed.
	 */
	@SuppressWarnings("unchecked")
	private static <T> T mutable(T json) {
		if (json instanceof Map<?, ?> map) {
			Map<String, Object> result = new LinkedHashMap<>();
			map.forEach((key, value) -> result.put((String) key, mutable(value)));
			return (T) result;
		}
		if (json instanceof List<?> list) {
			List<Object> result = new ArrayList<>();
			for (Object item : list) {
				result.add(mutable(item));
			}
			return (T) result;
		}
		return json;
	}

	/**
	 * The path of the member of an object a refusal at the given path is shown at: the longest
	 * written path the refusal's path starts with, if it names a member (not an object as a whole);
	 * <code>null</code> otherwise.
	 */
	private String memberPath(String path) {
		String current = path;
		while (current != null && !current.isEmpty()) {
			Source source = _sources.get(current);
			if (source != null) {
				return source.attribute() == null || current.endsWith("]") ? null : current;
			}
			int cut = Math.max(current.lastIndexOf('.'), current.lastIndexOf('['));
			if (cut <= 0) {
				return null;
			}
			current = current.substring(0, cut);
		}
		return null;
	}

	/**
	 * Replaces the member at the given path of the rules by a value the loader accepts, so that the
	 * refusals of the other fields show: an optional member is left out, an id or name replaced by a
	 * valid one, a trigger whose only field is refused by a start trigger, a write or parameter action
	 * whose target is refused by a log action of its value (the value is checked without the
	 * conversion to the target), a timer reference by a timer added to the rule.
	 *
	 * @return Whether the member could be neutralized.
	 */
	@SuppressWarnings("unchecked")
	private boolean neutralize(List<Object> rules, String path) {
		int dot = path.lastIndexOf('.');
		if (dot < 0) {
			return false;
		}
		String member = path.substring(dot + 1);
		Object parentValue = navigate(rules, path.substring(0, dot));
		if (!(parentValue instanceof Map<?, ?>)) {
			return false;
		}
		Map<String, Object> parent = (Map<String, Object>) parentValue;
		Matcher choice = CHOICE.matcher(path);
		if (choice.matches()) {
			// A refused choice: the parameter is checked without its choices.
			return navigate(rules, choice.group(1)) instanceof Map<?, ?> parameter
				&& ((Map<String, Object>) parameter).remove("choices") != null;
		}
		String kind = parent.get("kind") instanceof String text ? text : null;
		Source source = _sources.get(path);
		switch (member) {
			case "id":
				parent.put("id", ISOLATED + (++_isolatedIds));
				return true;
			case "name":
			case "label":
				parent.put(member, "x");
				return true;
			case "default":
				parent.put("default", stubValue(parent.get("type") instanceof String type ? type : "real"));
				parent.remove("min");
				parent.remove("max");
				return true;
			case "initialState":
				if (parent.get("states") instanceof List<?> states && !states.isEmpty()
					&& states.get(0) instanceof Map<?, ?> first) {
					parent.put("initialState", first.get("id"));
				} else {
					parent.remove("initialState");
				}
				return true;
			case "min":
			case "max":
			case "step":
			case "unit":
			case "choices":
			case "from":
			case "to":
			case "on":
			case "origin":
			case "onlyOnChange":
			case "reasons":
			case "enabled":
			case "enabledAdjustable":
			case "adjustable":
				return parent.remove(member) != null;
			case "condition":
				if ("match".equals(kind)) {
					return start(parent);
				}
				return parent.remove(member) != null;
			case "duration":
				if (kind == null) {
					// The duration of a timer declaration.
					parent.put("duration", RuleText.literal("duration", Long.valueOf(100)));
					return true;
				}
				return parent.remove(member) != null;
			case "datapoint":
			case "parameter":
				if ("write".equals(kind) || "setParameter".equals(kind) || "read".equals(kind)) {
					return log(parent, path.substring(0, dot), source);
				}
				return kind != null && start(parent);
			case "after":
				return "silence".equals(kind) && start(parent);
			case "schedule":
				return kind != null && start(parent);
			case "timer":
				if ("timer".equals(kind)) {
					return start(parent);
				}
				return kind != null && isolatedTimer(rules, path, parent);
			default:
				return false;
		}
	}

	/** The types of the parts of a timeline. */
	private static final Set<String> TIMELINE_TYPES = Set.of("RuleTimeline", "TimelinePlan", "TimelinePoint");

	private static final Pattern TIMELINE_PATH = Pattern.compile("(rules\\[\\d+\\])\\.timeline(?:\\..*)?");

	private static final Pattern POINT_PATH =
		Pattern.compile("(rules\\[\\d+\\]\\.timeline\\.plans\\[\\d+\\]\\.points\\[\\d+\\])(?:\\.([A-Za-z]+).*)?");

	private static final Pattern ASSIGNMENT_PLAN_PATH =
		Pattern.compile("rules\\[\\d+\\]\\.timeline\\.assignments\\[\\d+\\]\\.plan");

	/**
	 * Neutralizes a refused part of a timeline (homecontrol <code>spec/rules.md</code> 2.8) so that
	 * the refusal of the checked field shows: for a field outside the timeline the timeline is left
	 * out (with a stub reaction where the rule has none); inside it, a refused point of another
	 * point is replaced by a valid clock point, a refused offset or clamp of the field's point left
	 * out, an assignment naming no plan made to name the first plan.
	 *
	 * @return Whether something was neutralized.
	 */
	@SuppressWarnings("unchecked")
	private boolean neutralizeTimeline(List<Object> rules, String path, Source field) {
		Matcher timelinePath = TIMELINE_PATH.matcher(path);
		if (!timelinePath.matches() || !(navigate(rules, timelinePath.group(1)) instanceof Map<?, ?> found)) {
			return false;
		}
		Map<String, Object> rule = (Map<String, Object>) found;
		if (!TIMELINE_TYPES.contains(field.object().tType().getName())) {
			rule.remove("timeline");
			if (!(rule.get("reactions") instanceof List<?> reactions) || reactions.isEmpty()) {
				rule.put("reactions", new ArrayList<>(List.of(mutable(STUB_REACTION))));
			}
			return true;
		}
		Matcher point = POINT_PATH.matcher(path);
		if (point.matches()) {
			Source at = _sources.get(point.group(1));
			if (at == null || !(navigate(rules, point.group(1)) instanceof Map<?, ?> json)) {
				return false;
			}
			Map<String, Object> pointJson = (Map<String, Object>) json;
			if (at.object() != field.object()) {
				Object state = rule.get("states") instanceof List<?> states && !states.isEmpty()
					&& states.get(0) instanceof Map<?, ?> first ? first.get("id") : null;
				pointJson.clear();
				pointJson.put("time", Map.of("hour", Long.valueOf(0), "minute", Long.valueOf(0), "second", Long.valueOf(0)));
				pointJson.put("state", state);
				return true;
			}
			String member = point.group(2);
			if ("offset".equals(member) || "notBefore".equals(member) || "notAfter".equals(member)) {
				return pointJson.remove(member) != null;
			}
			return false;
		}
		if (ASSIGNMENT_PLAN_PATH.matcher(path).matches() && navigate(rules, path.substring(0, path.lastIndexOf('.'))) instanceof Map<?, ?> json
			&& navigate(rules, timelinePath.group(1) + ".timeline.plans[0].id") instanceof String first) {
			((Map<String, Object>) json).put("plan", first);
			return true;
		}
		return false;
	}

	/** Makes the trigger a start trigger. */
	private static boolean start(Map<String, Object> trigger) {
		trigger.clear();
		trigger.put("kind", "start");
		return true;
	}

	/**
	 * Makes the write or parameter action a log action of its value, whose refusals are shown at the
	 * value.
	 */
	private boolean log(Map<String, Object> action, String path, Source source) {
		Object value = action.get("value");
		action.clear();
		action.put("kind", "log");
		action.put("level", "info");
		List<Object> message = new ArrayList<>();
		if (value != null) {
			message.add(value);
			if (source != null) {
				source(path + ".message[0]", source.object(), "value");
			}
		}
		action.put("message", message);
		_sources.remove(path + ".datapoint");
		_sources.remove(path + ".parameter");
		return true;
	}

	/**
	 * Lets the timer action at the given path refer to a timer added to its rule.
	 */
	@SuppressWarnings("unchecked")
	private boolean isolatedTimer(List<Object> rules, String path, Map<String, Object> action) {
		int end = path.indexOf(']');
		if (!path.startsWith("rules[") || end < 0 || !(navigate(rules, path.substring(0, end + 1)) instanceof Map<?, ?> found)) {
			return false;
		}
		Map<String, Object> rule = (Map<String, Object>) found;
		String id = ISOLATED + (++_isolatedIds);
		Map<String, Object> timer = new LinkedHashMap<>();
		timer.put("id", id);
		timer.put("duration", RuleText.literal("duration", Long.valueOf(100)));
		List<Object> timers = rule.get("timers") instanceof List<?> list ? (List<Object>) list : new ArrayList<>();
		timers.add(timer);
		rule.put("timers", timers);
		action.put("timer", id);
		return true;
	}

	/**
	 * The value at the given path (<code>rules[0].reactions[1].actions[0]</code>) of the rules.
	 */
	private static Object navigate(List<Object> rules, String path) {
		Object current = Map.of("rules", rules);
		Matcher segment = SEGMENT.matcher(path);
		int pos = 0;
		while (pos < path.length()) {
			if (!segment.find(pos) || segment.start() != pos) {
				return null;
			}
			if (segment.group(1) != null) {
				current = current instanceof Map<?, ?> map ? map.get(segment.group(1)) : null;
			} else {
				int index = Integer.parseInt(segment.group(2));
				current = current instanceof List<?> list && index < list.size() ? list.get(index) : null;
			}
			if (current == null) {
				return null;
			}
			pos = segment.end();
		}
		return current;
	}

	private static final Pattern CHOICE = Pattern.compile("(.*)\\.choices\\[\\d+\\]\\.(?:value|label)");

	private static final Pattern SEGMENT = Pattern.compile("\\.?([A-Za-z]+)|\\[(\\d+)\\]");

	private Map<String, Object> ruleStub(TLObject rule, String id) {
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", id);
		result.put("name", "x");
		List<Object> states = new ArrayList<>();
		Set<String> stateIds = new HashSet<>();
		for (TLObject state : objects(((Rule) rule).getStates())) {

			String stateId = text(state, "identifier");
			if (stateId != null && RuleLoader.validIdentifier(stateId) && stateIds.add(stateId)) {
				states.add(Map.of("id", stateId));
			}
		}
		if (!states.isEmpty()) {
			result.put("states", states);
			result.put("initialState", ((Map<?, ?>) states.get(0)).get("id"));
		}
		result.put("reactions", List.of(STUB_REACTION));
		return result;
	}

	private ResKey checkSchedules(TLObject project, Source field, boolean syntax) {
		List<Object> schedules = schedules(project);
		String problem = syntaxProblem(field);
		if (syntax || problem != null) {
			return syntax ? syntaxMessage(problem) : null;
		}
		Schedule.Loaded loaded = Schedule.load(schedules == null ? List.of() : schedules, directory(project));
		for (Schedule.Refusal refusal : loaded.refusals()) {
			if (field.equals(sourceAt(refusal.path()))) {
				// The datapoints by their names (haumacher/ehome #118).
				return I18NConstants.RULE_REFUSED__REASON.fill(DatapointNames.of(project).names(refusal.message()));
			}
		}
		return null;
	}

	/**
	 * The datapoints of the project's image as the loaders see them, with those the rules of the
	 * project imply (the datapoints of their parameters, spec/rules.md 8.6): built once per state of
	 * the data ({@link ImageCache}).
	 */
	static ImageValidator.Directory directory(TLObject project) {
		return ImageCache.get(project).directory();
	}

}
