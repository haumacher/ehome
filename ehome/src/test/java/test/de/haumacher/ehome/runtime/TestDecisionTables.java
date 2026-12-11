/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.runtime;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import junit.framework.Test;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;

import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLEnumeration;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.knx.GA;
import de.haumacher.ehome.knx.GroupAddressStyle;
import de.haumacher.ehome.model.datapoint.DatapointMainType;
import de.haumacher.ehome.model.datapoint.DatapointSubtype;
import de.haumacher.ehome.model.datapoint.DatapointType;
import de.haumacher.ehome.model.logical.GroupAddress;
import de.haumacher.ehome.model.logical.ProjectDatapoint;
import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.ApplicationDatapoint;
import de.haumacher.ehome.model.runtime.DecisionCondition;
import de.haumacher.ehome.model.runtime.DecisionInput;
import de.haumacher.ehome.model.runtime.DecisionOutput;
import de.haumacher.ehome.model.runtime.DecisionRow;
import de.haumacher.ehome.model.runtime.DecisionTable;
import de.haumacher.ehome.model.runtime.Reaction;
import de.haumacher.ehome.model.runtime.Rule;
import de.haumacher.ehome.model.runtime.RuleState;
import de.haumacher.ehome.model.runtime.RuleTimeline;
import de.haumacher.ehome.model.runtime.RuleTimer;
import de.haumacher.ehome.model.runtime.StartTimerAction;
import de.haumacher.ehome.model.runtime.TimelinePlan;
import de.haumacher.ehome.model.runtime.TimelinePoint;
import de.haumacher.ehome.model.runtime.WriteAction;
import de.haumacher.ehome.rules.ParameterStore;
import de.haumacher.ehome.rules.Val;
import de.haumacher.ehome.runtime.DecisionCellCleanup;
import de.haumacher.ehome.runtime.DecisionTables;
import de.haumacher.ehome.runtime.ImageReport;
import de.haumacher.ehome.runtime.Json;
import de.haumacher.ehome.runtime.PlanDays;
import de.haumacher.ehome.runtime.RuleExport;
import de.haumacher.ehome.runtime.RuleFunctions;
import de.haumacher.ehome.runtime.RuleImport;
import de.haumacher.ehome.runtime.RuleReferences;
import de.haumacher.ehome.runtime.RuntimeImage;
import de.haumacher.ehome.runtime.StateDatapoints;
import de.haumacher.ehome.simulation.Simulation;

/**
 * The decision table of a rule (haumacher/ehome #249) on the owner's example: "Sonnenschutz (ja/nein),
 * Wetter (sonnig/bewölkt), Tageszeit (nacht/tag/sonne-vor-fenster), Anwesenheit (anwesend/abwesend)
 * ... abwesend -> 100%, nacht &amp; sommer -> 80%, nacht &amp; winter 100%, sonne-vor-fenster &amp; sonnig
 * -> 50%, sonst: 0%. Der Zustand Tageszeit ist zeitgeführt. Anwesenheit ist ein KNX-Datenpunkt.
 * Sonnenschutz ist ein Anwendungsdatenpunkt."
 *
 * <p>
 * Anwesenheit is a boolean group address, Sonnenschutz a boolean application datapoint, Jahreszeit
 * <code>month(today())</code>, Wetter the cloud cover (an application datapoint, sunny below 30),
 * Tageszeit the state of a rule with a timeline (<code>state("tageszeit")</code>); the table writes
 * the positions of two blinds. Budget: under 5 s (one project, built without an ETS import; the
 * simulations run a few hours of the 1-minute timer).
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestDecisionTables extends BasicTestCase {

	/** Wednesday 2026-07-15, 23:00 local (CEST): night in summer. */
	private static final Instant NIGHT = Instant.parse("2026-07-15T21:00:00Z");

	private TLObject _main;

	private Project _project;

	private GroupAddress _presence;

	private String _presenceId;

	private ApplicationDatapoint _protection;

	private ApplicationDatapoint _clouds;

	private ApplicationDatapoint _blind1;

	private ApplicationDatapoint _blind2;

	private Rule _daytime;

	private Rule _rule;

	private DecisionTable _table;

	private DecisionInput _anwesenheit;

	private DecisionInput _sonnenschutz;

	private DecisionInput _jahreszeit;

	private DecisionInput _wetter;

	private DecisionInput _tageszeit;

	private DecisionOutput _out1;

	private DecisionOutput _out2;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DatapointMainType main = (DatapointMainType) create("ehome.datapoint:DatapointMainType");
			main.setNumber(1);
			main.setExtId("TEST-DECISION-1");
			DatapointSubtype bool = (DatapointSubtype) create("ehome.datapoint:DatapointSubtype");
			bool.setNumber(1);
			bool.setExtId("TEST-DECISION-1-1");
			main.setSubtypes(List.of(bool));
			_main = main;

			_project = (Project) create("ehome.project:Project");
			_project.setName("Decision table");
			_project.setExtId("decision-table");
			_project.setTimeZone("CET-1CEST,M3.5.0,M10.5.0/3");
			_project.setLatitude(Double.valueOf(48.137));
			_project.setLongitude(Double.valueOf(11.576));
			_presence = (GroupAddress) create("ehome.logical:GroupAddress");
			_presence.setName("Anwesenheit");
			_presence.setAddress(new GA((1 << 11) | (5 << 8) | 1, GroupAddressStyle.ThreeLevel));
			_presence.setDatapointTypes(List.of((DatapointType) bool));
			_project.setGroupAddresses(Set.of(_presence));

			_protection = datapoint("sonnenschutz", "boolean", null);
			_clouds = datapoint("wetter", "real", null);
			_blind1 = datapoint("rollo1", "unsigned", "42");
			_blind2 = datapoint("rollo2", "unsigned", "42");

			// Tageszeit: a timeline, the state due now from the start.
			_daytime = (Rule) RuleFunctions.create(_project, "rules", runtime("Rule"));
			_daytime.setIdentifier("tageszeit");
			_daytime.setNameKey(ResKey.text("Tageszeit"));
			RuleState nacht = state(_daytime, "nacht", null);
			RuleState tag = state(_daytime, "tag", null);
			RuleState sonne = state(_daytime, "sonne", ResKey.text("Sonne vor Fenster"));
			_daytime.setInitialState(nacht);
			RuleTimeline timeline = (RuleTimeline) RuleFunctions.create(_daytime, "timeline", runtime("RuleTimeline"));
			TimelinePlan plan = (TimelinePlan) RuleFunctions.objects(timeline, "plans").get(0);
			plan.setLabel(ResKey.text("Jeden Tag"));
			point(plan, "06:00", tag);
			point(plan, "11:00", sonne);
			point(plan, "16:00", tag);
			point(plan, "22:00", nacht);

			_rule = (Rule) RuleFunctions.create(_project, "rules", runtime("Rule"));
			_rule.setIdentifier("rollaeden");
			_rule.setNameKey(ResKey.text("Rollläden"));
			_table = (DecisionTable) RuleFunctions.create(_rule, "decisionTable", runtime("DecisionTable"));
			tx.commit();
		}
		_presenceId = RuleReferences.datapointId(_project, _presence);
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_anwesenheit = input("Anwesenheit", "@\"" + _presenceId + "\"");
			_sonnenschutz = input("Sonnenschutz", "@sonnenschutz");
			_jahreszeit = input("Jahreszeit", "month(today())");
			_wetter = input("Wetter", "@wetter");
			_tageszeit = input("Tageszeit", "state(\"tageszeit\")");
			_out1 = output(_blind1);
			_out2 = output(_blind2);
			row(Map.of(_anwesenheit, "false"), "100");
			row(Map.of(_jahreszeit, "4..9", _tageszeit, "nacht"), "80");
			row(Map.of(_jahreszeit, "1..3, 10..12", _tageszeit, "nacht"), "100");
			row(Map.of(_tageszeit, "Sonne vor Fenster", _wetter, "< 30", _sonnenschutz, "true"), "50");
			row(Map.of(), "0");
			tx.commit();
		}
	}

	@Override
	protected void tearDown() throws Exception {
		SharedData.deleteProjects(List.of(_project));
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_main.tDelete();
			tx.commit();
		}
		super.tearDown();
	}

	/**
	 * The compiled rule: a timer of a minute (the table reads today()) with its reaction, and the
	 * reaction of the table, triggered by the start, the datapoints and the state datapoint the table
	 * reads and the timer, writing each blind with the first matching row, only on a change.
	 */
	public void testCompiled() throws Exception {
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		ImageReport report = image.validate();
		assertTrue(report.toString(), report.isValid());
		Map<?, ?> rule = rule(image, "rollaeden");
		assertEquals(List.of(Map.of("id", "decisionTable", "duration", Map.of("kind", "literal", "type", "duration",
			"value", Long.valueOf(60000)))), rule.get("timers"));
		List<?> reactions = (List<?>) rule.get("reactions");
		assertEquals(2, reactions.size());
		assertEquals(Json.parse("{\"triggers\": [{\"kind\": \"start\"}, {\"kind\": \"timer\", \"timer\": \"decisionTable\"}],"
			+ " \"actions\": [{\"kind\": \"restartTimer\", \"timer\": \"decisionTable\"}]}", 100), reactions.get(0));
		Map<?, ?> table = (Map<?, ?>) reactions.get(1);
		assertEquals(Json.parse("[{\"kind\": \"start\"}, {\"kind\": \"datapoint\", \"datapoint\": \"" + _presenceId + "\"},"
			+ " {\"kind\": \"datapoint\", \"datapoint\": \"rule/tageszeit/state\"},"
			+ " {\"kind\": \"datapoint\", \"datapoint\": \"sonnenschutz\"}, {\"kind\": \"datapoint\", \"datapoint\": \"wetter\"},"
			+ " {\"kind\": \"timer\", \"timer\": \"decisionTable\"}]", 100), table.get("triggers"));
		assertNull("An otherwise row: no guard.", table.get("condition"));
		List<?> actions = (List<?>) table.get("actions");
		assertEquals(2, actions.size());
		Map<?, ?> write = (Map<?, ?>) actions.get(0);
		assertEquals("rollo1", write.get("datapoint"));
		assertEquals(Boolean.TRUE, write.get("onlyOnChange"));
		assertEquals("if(@\"" + _presenceId + "\" == false, 100, if(between(month(today()), 4, 9)"
			+ " and state(\"tageszeit\") == \"nacht\", 80, if((between(month(today()), 1, 3) or between(month(today()), 10, 12))"
			+ " and state(\"tageszeit\") == \"nacht\", 100, if(@sonnenschutz == true and @wetter < 30"
			+ " and state(\"tageszeit\") == \"sonne\", 50, 0))))",
			de.haumacher.ehome.rules.RuleText.print(write.get("value")));
		assertEquals("rollo2", ((Map<?, ?>) actions.get(1)).get("datapoint"));
	}

	/**
	 * The owner's sequence in the simulation: started in a summer night with Anwesenheit unknown the
	 * blinds are not written; Anwesenheit known (present): 80; the day: 0; sun in front of the window,
	 * sunny, sun protection on: 50; leaving: 100.
	 */
	public void testSimulation() throws Exception {
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		Simulation simulation = new Simulation(image.getJson(), NIGHT.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			assertEquals("nacht", simulation.state("tageszeit"));
			assertBlinds(simulation, 42);
			simulation.advance(5 * 60_000L);
			assertBlinds(simulation, 42);

			assertNull(simulation.report(_presenceId, Val.ofBool(true)));
			assertBlinds(simulation, 80);

			// 07:00 local.
			simulation.advance(8 * 3600_000L - 5 * 60_000L);
			assertEquals("tag", simulation.state("tageszeit"));
			assertBlinds(simulation, 0);

			assertNull(simulation.report("wetter", Val.ofReal(10)));
			assertNull(simulation.report("sonnenschutz", Val.ofBool(true)));
			assertBlinds(simulation, 0);
			// 11:30 local.
			simulation.advance(4 * 3600_000L + 30 * 60_000L);
			assertEquals("sonne", simulation.state("tageszeit"));
			assertBlinds(simulation, 50);

			assertNull(simulation.report("wetter", Val.ofReal(80)));
			assertBlinds(simulation, 0);
			assertNull(simulation.report("wetter", Val.ofReal(20)));
			assertBlinds(simulation, 50);

			assertNull(simulation.report(_presenceId, Val.ofBool(false)));
			assertBlinds(simulation, 100);
		} finally {
			simulation.close();
		}
	}

	/**
	 * With a value while unknown (Anwesenheit: present) the blinds are written at the start.
	 */
	public void testValueWhileUnknown() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_anwesenheit.setUnknownValue("true");
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		assertTrue(image.validate().toString(), image.validate().isValid());
		Simulation simulation = new Simulation(image.getJson(), NIGHT.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			assertBlinds(simulation, 80);
			assertNull(simulation.report(_presenceId, Val.ofBool(false)));
			assertBlinds(simulation, 100);
		} finally {
			simulation.close();
		}
	}

	/**
	 * The table's rule before the rule whose state it reads, which takes its state at its start
	 * without an event (homecontrol spec/rules.md 7.5, 8.8): the table is evaluated again 100 ms after
	 * the start, when every rule has started.
	 */
	public void testBeforeTheStateRule() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_anwesenheit.setUnknownValue("true");
			_rule.setOrder(Integer.valueOf(0));
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		assertEquals("rollaeden", ((Map<?, ?>) ((List<?>) image.getJson().get("rules")).get(0)).get("id"));
		Simulation simulation = new Simulation(image.getJson(), NIGHT.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			// The state of the later rule is set quietly at its start; the table looks again once every
			// rule has started.
			simulation.advance(100);
			assertBlinds(simulation, 80);
			List<?> reactions = (List<?>) rule(image, "rollaeden").get("reactions");
			assertEquals(Json.parse("{\"triggers\": [{\"kind\": \"start\"}], \"actions\": [{\"kind\": \"restartTimer\","
				+ " \"timer\": \"decisionTable\", \"duration\": {\"kind\": \"literal\", \"type\": \"duration\", \"value\": 100}}]}",
				100), reactions.get(0));
		} finally {
			simulation.close();
		}
	}

	/**
	 * Without an otherwise row, a combination no row matches leaves the blinds unchanged: the
	 * reaction has the condition "a row matches".
	 */
	public void testWithoutOtherwise() throws Exception {
		DecisionRow otherwise = _table.getRows().get(4);
		assertNull(DecisionTables.rowProblem(otherwise));
		assertNull(problem(_table, "rows"));
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			otherwise.tDelete();
			tx.commit();
		}
		assertEquals("The decision table has no row whose cells are all empty: a combination no row matches leaves"
			+ " the outputs unchanged.", problem(_table, "rows"));
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		assertTrue(image.validate().toString(), image.validate().isValid());
		Map<?, ?> table = (Map<?, ?>) ((List<?>) rule(image, "rollaeden").get("reactions")).get(1);
		assertNotNull(table.get("condition"));
		Simulation simulation = new Simulation(image.getJson(), NIGHT.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			assertNull(simulation.report(_presenceId, Val.ofBool(true)));
			assertBlinds(simulation, 80);
			// The day: no row matches, the blinds stay.
			simulation.advance(8 * 3600_000L);
			assertEquals("tag", simulation.state("tageszeit"));
			assertBlinds(simulation, 80);
		} finally {
			simulation.close();
		}
	}

	/**
	 * The problems of a table: a cell that does not parse (an error of the field, the image refused at
	 * the cell), a word that is no choice of the input, a cell the controller would refuse (a type
	 * error), a row after the otherwise row, a row with the conditions of an earlier one, a missing
	 * value, a table without output.
	 */
	public void testProblems() throws Exception {
		DecisionRow summer = _table.getRows().get(1);
		DecisionCondition night = condition(summer, _tageszeit);
		for (DecisionRow row : _table.getRows()) {
			assertNull(DecisionTables.rowProblem(row));
			for (DecisionInput input : _table.getInputs()) {
				assertNull(DecisionTables.cellProblem(row, input));
			}
			for (DecisionOutput output : _table.getOutputs()) {
				assertNull(DecisionTables.cellProblem(row, output));
			}
		}

		// A cell that does not parse: an error.
		assertEquals("Not in the rule language: syntax error at character 2: a value expected",
			text(DecisionTables.fieldProblem(night, "text", "<", true)));
		// A word that is no state of the rule.
		assertEquals("\"mittag\" is not one of the choices nacht, tag, sonne.",
			text(DecisionTables.fieldProblem(night, "text", "mittag", false)));
		// A type error: the cloud cover is no truth value.
		DecisionCondition sunny = condition(_table.getRows().get(3), _wetter);
		String typeError = text(DecisionTables.fieldProblem(sunny, "text", "true", false));
		assertTrue(typeError, typeError.startsWith("The controller would refuse this: "));
		// A value the output cannot take.
		String valueError = text(DecisionTables.fieldProblem(summer.getValues().iterator().next(), "value", "\"x\"", false));
		assertTrue(valueError, valueError.startsWith("The controller would refuse this: "));

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			night.setText("mittag");
			tx.commit();
		}
		ImageReport report = RuntimeImage.build(_project, 1, NIGHT).validate();
		assertFalse(report.isValid());
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			night.setText("nacht");
			DecisionRow after = row(Map.of(_anwesenheit, "true"), "10");
			DecisionRow twice = row(Map.of(_jahreszeit, " 4 .. 9", _tageszeit, "NACHT"), "70");
			List<DecisionRow> rows = new ArrayList<>(_table.getRows());
			rows.remove(twice);
			rows.add(2, twice);
			_table.setRows(rows);
			assertSame(after, rows.get(6));
			tx.commit();
		}
		assertEquals("The row never matches: row 2 before it has the same conditions.",
			text(DecisionTables.rowProblem(_table.getRows().get(2))));
		assertEquals("The row never matches: row 6 before it matches everything.",
			text(DecisionTables.rowProblem(_table.getRows().get(6))));
		assertTrue("Rows that never match are no refusal of the image.",
			RuntimeImage.build(_project, 1, NIGHT).validate().isValid());

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DecisionTables.setCellText(_table.getRows().get(0), _out2, "");
			tx.commit();
		}
		assertEquals("The row has no value for rollo2.", text(DecisionTables.rowProblem(_table.getRows().get(0))));

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_out1.tDelete();
			_out2.tDelete();
			tx.commit();
		}
		assertEquals("The decision table has rows but no output.", problem(_table, "outputs"));
		for (DecisionRow row : _table.getRows()) {
			assertEquals("The cells of a deleted output go with it.", 0, row.getValues().size());
		}
	}

	/**
	 * The definitions of the assistant carry the table as such; read back into a rule of another id,
	 * the rule has the same table.
	 */
	public void testDefinitionsRoundTrip() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_anwesenheit.setUnknownValue("true");
			_anwesenheit.setDescription("KNX-Präsenz");
			_table.getRows().get(4).setDescription("sonst");
			tx.commit();
		}
		Map<?, ?> definition = definition("rollaeden");
		assertNull("The definitions compile nothing.", definition.get("timers"));
		assertEquals(List.of(), definition.get("reactions"));
		Map<?, ?> table = (Map<?, ?>) definition.get("decisionTable");
		assertEquals(Json.parse("{\"label\": \"Anwesenheit\", \"expression\": \"@\\\"" + _presenceId
			+ "\\\"\", \"unknownValue\": \"true\", \"description\": \"KNX-Präsenz\"}", 100),
			((List<?>) table.get("inputs")).get(0));
		assertEquals(Json.parse("{\"datapoint\": \"rollo1\"}", 100), ((List<?>) table.get("outputs")).get(0));
		assertEquals(Json.parse("{\"conditions\": [\"\", \"true\", \"\", \"< 30\", \"Sonne vor Fenster\"],"
			+ " \"values\": [\"50\", \"50\"]}", 100), ((List<?>) table.get("rows")).get(3));

		Map<String, Object> copy = new LinkedHashMap<>();
		definition.forEach((key, value) -> copy.put((String) key, value));
		copy.put("id", "rollaeden2");
		Rule imported;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			imported = (Rule) new RuleImport().importRules(_project, List.of(copy)).get(0);
			tx.commit();
		}
		Map<String, Object> again = new LinkedHashMap<>();
		definition("rollaeden2").forEach((key, value) -> again.put((String) key, value));
		again.put("id", "rollaeden");
		assertEquals(Json.write(definition), Json.write(again));
		assertEquals(5, imported.getDecisionTable().getRows().size());
	}

	/**
	 * A rule with a table and reactions and a timer of its own (named as the table's would be): both
	 * are exported, the table's timer under an id of its own.
	 */
	public void testTableBesideReactions() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			RuleTimer timer = (RuleTimer) RuleFunctions.create(_rule, "timers", runtime("RuleTimer"));
			timer.setIdentifier("decisionTable");
			timer.setDuration("5min");
			Reaction reaction = (Reaction) RuleFunctions.create(_rule, "reactions", runtime("Reaction"));
			RuleFunctions.create(reaction, "triggers", runtime("StartTrigger"));
			WriteAction write = (WriteAction) RuleFunctions.create(reaction, "actions", runtime("WriteAction"));
			write.setDatapoint(_protection);
			write.setValue("true");
			((StartTimerAction) RuleFunctions.create(reaction, "actions", runtime("StartTimerAction"))).setTimer(timer);
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		assertTrue(image.validate().toString(), image.validate().isValid());
		Map<?, ?> rule = rule(image, "rollaeden");
		List<?> timers = (List<?>) rule.get("timers");
		assertEquals(2, timers.size());
		assertEquals("decisionTable", ((Map<?, ?>) timers.get(0)).get("id"));
		assertEquals("decisionTable2", ((Map<?, ?>) timers.get(1)).get("id"));
		List<?> reactions = (List<?>) rule.get("reactions");
		assertEquals(3, reactions.size());
		assertEquals("sonnenschutz", ((Map<?, ?>) ((List<?>) ((Map<?, ?>) reactions.get(0)).get("actions")).get(0)).get("datapoint"));
		assertEquals("decisionTable2",
			((Map<?, ?>) ((List<?>) ((Map<?, ?>) reactions.get(1)).get("actions")).get(0)).get("timer"));
	}

	// ---- helpers -----------------------------------------------------------------------------

	private Map<?, ?> definition(String id) {
		List<Object> rules = RuleExport.definitions().rules(_project);
		for (Object rule : rules) {
			if (id.equals(((Map<?, ?>) rule).get("id"))) {
				return (Map<?, ?>) rule;
			}
		}
		throw new AssertionError("No rule " + id);
	}

	private static Map<?, ?> rule(RuntimeImage image, String id) {
		for (Object rule : (List<?>) image.getJson().get("rules")) {
			if (id.equals(((Map<?, ?>) rule).get("id"))) {
				return (Map<?, ?>) rule;
			}
		}
		throw new AssertionError("No rule " + id);
	}

	private static void assertBlinds(Simulation simulation, long position) {
		for (String blind : List.of("rollo1", "rollo2")) {
			Val value = simulation.value(blind);
			assertTrue(blind + " has a value", value != null && value.has());
			assertEquals(blind, position, Math.round(value.number()));
		}
	}

	private static String problem(TLObject obj, String attribute) {
		return text(DecisionTables.fieldProblem(obj, attribute, obj.tValueByName(attribute), false));
	}

	private static String text(ResKey key) {
		return key == null ? null : Resources.getInstance().getString(key);
	}

	private static DecisionCondition condition(DecisionRow row, DecisionInput input) {
		for (DecisionCondition cell : row.getConditions()) {
			if (cell.getInput() == input) {
				return cell;
			}
		}
		throw new AssertionError("No cell");
	}

	private ApplicationDatapoint datapoint(String id, String type, String initial) {
		ApplicationDatapoint result =
			(ApplicationDatapoint) RuleFunctions.create(_project, "applicationDatapoints", runtime("ApplicationDatapoint"));
		result.setIdentifier(id);
		result.setType(((TLEnumeration) TLModelUtil.findType("ehome.runtime:DatapointValueType")).getClassifier(type));
		result.setInitial(initial);
		return result;
	}

	private static RuleState state(Rule rule, String id, ResKey label) {
		RuleState result = (RuleState) RuleFunctions.create(rule, "states", runtime("RuleState"));
		result.setIdentifier(id);
		result.setLabel(label);
		return result;
	}

	private static void point(TLObject plan, String time, RuleState state) {
		TimelinePoint result = (TimelinePoint) RuleFunctions.create(plan, "points", runtime("TimelinePoint"));
		result.setTime(time);
		result.setState(state);
	}

	private DecisionInput input(String label, String expression) {
		DecisionInput result = (DecisionInput) RuleFunctions.create(_table, "inputs", runtime("DecisionInput"));
		result.setLabel(ResKey.text(label));
		result.setExpression(expression);
		return result;
	}

	private DecisionOutput output(ProjectDatapoint datapoint) {
		DecisionOutput result = (DecisionOutput) RuleFunctions.create(_table, "outputs", runtime("DecisionOutput"));
		result.setDatapoint(datapoint);
		return result;
	}

	private DecisionRow row(Map<DecisionInput, String> conditions, String value) {
		DecisionRow result = (DecisionRow) RuleFunctions.create(_table, "rows", runtime("DecisionRow"));
		for (Map.Entry<DecisionInput, String> condition : conditions.entrySet()) {
			DecisionTables.setCellText(result, condition.getKey(), condition.getValue());
		}
		for (DecisionOutput output : _table.getOutputs()) {
			DecisionTables.setCellText(result, output, value);
		}
		return result;
	}

	private static TLClass runtime(String name) {
		return (TLClass) TLModelUtil.findType("ehome.runtime:" + name);
	}

	private static TLObject create(String type) {
		return ModelService.getInstance().getFactory().createObject((TLClass) TLModelUtil.findType(type));
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestDecisionTables.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE,
			StateDatapoints.Module.INSTANCE, PlanDays.Module.INSTANCE, DecisionCellCleanup.Module.INSTANCE));
	}

}
