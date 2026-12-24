/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.runtime;

import java.time.Instant;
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
import com.top_logic.layout.react.control.CommandErrors;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLEnumeration;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;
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
import de.haumacher.ehome.model.runtime.Rule;
import de.haumacher.ehome.model.runtime.RuleState;
import de.haumacher.ehome.model.runtime.RuleTimeline;
import de.haumacher.ehome.model.runtime.TimelinePlan;
import de.haumacher.ehome.model.runtime.TimelinePoint;
import de.haumacher.ehome.rules.ParameterStore;
import de.haumacher.ehome.rules.Val;
import de.haumacher.ehome.runtime.DecisionCellCleanup;
import de.haumacher.ehome.runtime.DecisionTables;
import de.haumacher.ehome.runtime.ImageReport;
import de.haumacher.ehome.runtime.PlanDays;
import de.haumacher.ehome.runtime.RuleExport;
import de.haumacher.ehome.runtime.RuleFunctions;
import de.haumacher.ehome.runtime.RuleReferences;
import de.haumacher.ehome.runtime.RuntimeImage;
import de.haumacher.ehome.runtime.StateDatapoints;
import de.haumacher.ehome.simulation.Simulation;

/**
 * Probe of the decision table (haumacher/ehome #249), composed with deletion, alternatives and a
 * second table reading the first one's output. The setup is that of {@link TestDecisionTables}: the owner's example: "Sonnenschutz (ja/nein),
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
public class TestDecisionTablesProbe extends BasicTestCase {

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
	 * A cell that does not parse is refused with the reason, for a condition and for a value; the
	 * stored text stays (haumacher/ehome #249).
	 */
	public void testBadCellRefused() throws Exception {
		DecisionRow row = _table.getRows().get(1);
		for (TLObject column : List.of(_jahreszeit, _table.getOutputs().iterator().next())) {
			String before = DecisionTables.cellText(row, column);
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				DecisionTables.setCellText(row, column, "< <");
				tx.commit();
				fail("The cell does not parse.");
			} catch (TopLogicException expected) {
				String problems = CommandErrors.text(expected);
				assertTrue(problems, problems.contains("Not in the rule language"));
			}
			assertEquals(before, DecisionTables.cellText(row, column));
			assertNull(DecisionTables.cellProblem(row, column));
		}
	}

	/** A deleted input takes its cells along; the table still compiles and validates. */
	public void testDeleteInput() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_tageszeit.tDelete();
			tx.commit();
		}
		for (DecisionRow row : _table.getRows()) {
			for (DecisionCondition cell : row.getConditions()) {
				assertTrue(cell.getInput() != null && cell.getInput().tValid());
			}
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		ImageReport report = image.validate();
		assertTrue(report.toString(), report.isValid());
		String value = de.haumacher.ehome.rules.RuleText.print(
			((Map<?, ?>) ((List<?>) ((Map<?, ?>) ((List<?>) rule(image, "rollaeden").get("reactions")).get(1)).get("actions")).get(0)).get("value"));
		assertFalse(value, value.contains("tageszeit"));
	}

	/** Alternatives of state choices by id and label in one cell. */
	public void testAlternativesOnState() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DecisionRow sunRow = _table.getRows().get(3);
			DecisionTables.setCellText(sunRow, _tageszeit, "tag, Sonne vor Fenster");
			_anwesenheit.setUnknownValue("true");
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		assertTrue(image.validate().toString(), image.validate().isValid());
		Simulation simulation = new Simulation(image.getJson(), NIGHT.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			assertBlinds(simulation, 80);
			assertNull(simulation.report("wetter", Val.ofReal(10)));
			assertNull(simulation.report("sonnenschutz", Val.ofBool(true)));
			// 07:00 local: tag, now matched by the sun row.
			simulation.advance(8 * 3600_000L);
			assertEquals("tag", simulation.state("tageszeit"));
			assertBlinds(simulation, 50);
		} finally {
			simulation.close();
		}
	}

	/** A second table reads the first one's output datapoint. */
	public void testChained() throws Exception {
		ApplicationDatapoint dark;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_anwesenheit.setUnknownValue("true");
			dark = datapoint("dunkel", "boolean", null);
			Rule second = (Rule) RuleFunctions.create(_project, "rules", runtime("Rule"));
			second.setIdentifier("dunkel");
			second.setNameKey(ResKey.text("Dunkel"));
			DecisionTable table = (DecisionTable) RuleFunctions.create(second, "decisionTable", runtime("DecisionTable"));
			DecisionInput in = (DecisionInput) RuleFunctions.create(table, "inputs", runtime("DecisionInput"));
			in.setExpression("@rollo1");
			DecisionOutput out = (DecisionOutput) RuleFunctions.create(table, "outputs", runtime("DecisionOutput"));
			out.setDatapoint(dark);
			DecisionRow r1 = (DecisionRow) RuleFunctions.create(table, "rows", runtime("DecisionRow"));
			DecisionTables.setCellText(r1, in, ">= 80");
			DecisionTables.setCellText(r1, out, "true");
			DecisionRow r2 = (DecisionRow) RuleFunctions.create(table, "rows", runtime("DecisionRow"));
			DecisionTables.setCellText(r2, out, "false");
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NIGHT);
		assertTrue(image.validate().toString(), image.validate().isValid());
		assertNull("No timer: the second table reads no time.", rule(image, "dunkel").get("timers"));
		Simulation simulation = new Simulation(image.getJson(), NIGHT.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			simulation.advance(1000);
			assertEquals(Boolean.TRUE, Boolean.valueOf(simulation.value("dunkel").bool()));
			// 07:00 local: blinds open, not dark.
			simulation.advance(8 * 3600_000L);
			assertEquals(Boolean.FALSE, Boolean.valueOf(simulation.value("dunkel").bool()));
		} finally {
			simulation.close();
		}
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
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestDecisionTablesProbe.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE,
			StateDatapoints.Module.INSTANCE, PlanDays.Module.INSTANCE, DecisionCellCleanup.Module.INSTANCE));
	}

}
