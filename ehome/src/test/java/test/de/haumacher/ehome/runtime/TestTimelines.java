/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.runtime;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import junit.framework.Test;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;

import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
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
import de.haumacher.ehome.model.logical.GroupAddressDefinition;
import de.haumacher.ehome.model.logical.ProjectDatapoint;
import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.ApplicationDatapoint;
import de.haumacher.ehome.model.runtime.DatapointElement;
import de.haumacher.ehome.model.runtime.DatapointTrigger;
import de.haumacher.ehome.model.runtime.Page;
import de.haumacher.ehome.model.runtime.Rule;
import de.haumacher.ehome.model.runtime.RuleState;
import de.haumacher.ehome.model.runtime.RuleTimeline;
import de.haumacher.ehome.model.runtime.RuleTimer;
import de.haumacher.ehome.model.runtime.TimelinePlan;
import de.haumacher.ehome.model.runtime.TimelinePoint;
import de.haumacher.ehome.model.runtime.WriteAction;
import de.haumacher.ehome.rules.ParameterStore;
import de.haumacher.ehome.runtime.DatapointNames;
import de.haumacher.ehome.runtime.ImageComparison;
import de.haumacher.ehome.runtime.ImageReport;
import de.haumacher.ehome.runtime.Json;
import de.haumacher.ehome.runtime.Pages;
import de.haumacher.ehome.runtime.PlanDays;
import de.haumacher.ehome.runtime.RuleFunctions;
import de.haumacher.ehome.runtime.RuleExport;
import de.haumacher.ehome.runtime.RuleImport;
import de.haumacher.ehome.runtime.RuleReferences;
import de.haumacher.ehome.runtime.RuntimeImage;
import de.haumacher.ehome.runtime.StateDatapoints;
import de.haumacher.ehome.runtime.TimelineDaysMigration;
import de.haumacher.ehome.simulation.Simulation;

/**
 * The timeline of a rule with states and the datapoint of a rule's state (haumacher/ehome #140,
 * homecontrol <code>spec/rules.md</code> 2.8, 7.13, 8.8): the heating program of the issue built
 * through the model exports as the specification's image <code>heating-timeline.json</code>, each
 * refusal of the timeline shows at its field, the state datapoint is named, referenced by a rule and
 * a control page and simulated, and a deploy that removes a state the deployed timeline names warns.
 *
 * <p>
 * The project is built without an ETS import: two group addresses of DPT 20.102 (HVAC mode) of a
 * datapoint type created for the test.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestTimelines extends BasicTestCase {

	private static final Instant NOW = Instant.parse("2026-11-16T04:00:00Z");

	private static final File FIXTURE = new File("src/test/fixtures/homecontrol/images/heating-timeline.json");

	private Project _project;

	private TLObject _main;

	private Rule _rule;

	private RuleState _comfort;

	private RuleState _standby;

	private RuleState _night;

	private RuleTimeline _timeline;

	private TimelinePlan _workday;

	private TimelinePlan _weekend;

	private GroupAddress _living;

	private GroupAddress _bedroom;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DatapointMainType main = (DatapointMainType) create("ehome.datapoint:DatapointMainType");
			main.setNumber(20);
			main.setExtId("TEST-TIMELINES-20");
			DatapointSubtype hvac = (DatapointSubtype) create("ehome.datapoint:DatapointSubtype");
			hvac.setNumber(102);
			hvac.setExtId("TEST-TIMELINES-20-102");
			main.setSubtypes(List.of(hvac));
			_main = main;

			_project = (Project) create("ehome.project:Project");
			_project.setName("Heating program");
			_project.setExtId("heating-timeline");
			_project.setTimeZone("CET-1CEST,M3.5.0,M10.5.0/3");
			_project.setLatitude(Double.valueOf(48.137));
			_project.setLongitude(Double.valueOf(11.576));
			_living = address("Living room HVAC mode", 1, hvac);
			_bedroom = address("Bedroom HVAC mode", 2, hvac);
			_project.setGroupAddresses(Set.of(_living, _bedroom));

			_rule = (Rule) RuleFunctions.create(_project, "rules", runtime("Rule"));
			_rule.setIdentifier("heating");
			_rule.setNameKey(text("Heating program", "Heizprogramm"));
			_comfort = state("comfort", text("Comfort", "Komfort"), "1");
			_standby = state("standby", text("Standby", "Standby"), "2");
			_night = state("night", text("Night", "Nacht"), "3");
			_rule.setInitialState(_comfort);

			_timeline = (RuleTimeline) RuleFunctions.create(_rule, "timeline", runtime("RuleTimeline"));
			// The new timeline's plan becomes the workday.
			_workday = (TimelinePlan) RuleFunctions.objects(_timeline, "plans").get(0);
			_workday.setIdentifier("workday");
			_workday.setLabel(text("Workday", "Werktag"));
			point(_workday, "06:00", _comfort);
			point(_workday, "08:00", _standby);
			point(_workday, "16:00", _comfort);
			point(_workday, "22:00", _night);
			_weekend = (TimelinePlan) RuleFunctions.create(_timeline, "plans", runtime("TimelinePlan"));
			_weekend.setIdentifier("weekend");
			_weekend.setLabel(text("Weekend", "Wochenende"));
			point(_weekend, "07:30", _comfort);
			point(_weekend, "23:00", _night);
			assertEquals("The first plan of a new timeline holds every weekday.", 7, _workday.getDays().size());
			assertEquals("A further plan is proposed on the days no plan holds: none.", Set.of(), _weekend.getDays());
			_weekend.setDays(days("saturday", "sunday"));
			tx.commit();
		}
		assertEquals("Choosing Saturday and Sunday for the weekend takes them from the workday.",
			days("monday", "tuesday", "wednesday", "thursday", "friday"), _workday.getDays());
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			Page page = (Page) Pages.insert(_project, null, Pages.PAGE, null);
			page.setNameKey(text("Heating", "Heizung"));
			page.setIdentifier("heating");
			TLObject section = Pages.insert(_project, page, Pages.SECTION, null);
			Pages.insert(_project, section, Pages.DATAPOINT, List.of(StateDatapoints.of(_rule), _living, _bedroom));
			List<TLObject> elements = RuleFunctions.objects(section, "elements");
			((DatapointElement) elements.get(1)).setReadOnly(true);
			((DatapointElement) elements.get(2)).setReadOnly(true);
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
	 * Acceptance of haumacher/ehome #140: the heating program exports as the specification's image,
	 * as JSON values, apart from <code>comment</code>, <code>generatedAt</code> and
	 * <code>generator</code>.
	 */
	public void testHeatingExport() throws Exception {
		assertNotNull("Every rule has its state datapoint.", StateDatapoints.of(_rule));
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		ImageReport report = image.validate();
		assertTrue(report.toString(), report.isValid());

		Map<String, Object> expected = mutable(Json.parse(Files.readString(FIXTURE.toPath(), StandardCharsets.UTF_8), 100));
		expected.remove("comment");
		Map<String, Object> actual = mutable(image.getJson());
		((Map<?, ?>) actual.get("image")).remove("generatedAt");
		((Map<?, ?>) actual.get("image")).remove("generator");
		assertEquals(Json.write(normalize(expected)), Json.write(normalize(actual)));
	}

	/**
	 * The descriptions of a timer and of a state are for people: the image carries them as the member
	 * <code>description</code>, which the controller ignores, the image stays valid, and the rule
	 * import keeps them without a note.
	 */
	public void testTimerAndStateDescriptions() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			RuleTimer timer = (RuleTimer) RuleFunctions.create(_rule, "timers", runtime("RuleTimer"));
			timer.setIdentifier("boost");
			timer.setDuration("30min");
			timer.setDescription("How long a boost holds comfort.");
			_night.setDescription("Lowered temperature while everybody sleeps.");
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		ImageReport report = image.validate();
		assertTrue(report.toString(), report.isValid());
		Map<?, ?> rule = (Map<?, ?>) ((List<?>) image.getJson().get("rules")).get(0);
		Map<?, ?> timerJson = (Map<?, ?>) ((List<?>) rule.get("timers")).get(0);
		assertEquals("How long a boost holds comfort.", timerJson.get("description"));
		List<?> states = (List<?>) rule.get("states");
		assertEquals("Lowered temperature while everybody sleeps.", ((Map<?, ?>) states.get(2)).get("description"));
		assertFalse("A state without a description has none in the image.",
			((Map<?, ?>) states.get(0)).containsKey("description"));

		Map<String, Object> copy = mutable(Json.parse(Json.write(rule), 100));
		copy.put("id", "heatingCopy");
		RuleImport importer = new RuleImport();
		Rule imported;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			imported = (Rule) importer.importRules(_project, List.of(copy)).get(0);
			tx.commit();
		}
		assertEquals(List.of(), importer.getNotes());
		assertEquals("How long a boost holds comfort.",
			((RuleTimer) RuleFunctions.objects(imported, "timers").get(0)).getDescription());
		assertEquals("Lowered temperature while everybody sleeps.",
			((RuleState) RuleFunctions.objects(imported, "states").get(2)).getDescription());
		assertNull(((RuleState) RuleFunctions.objects(imported, "states").get(0)).getDescription());
	}

	/**
	 * Every refusal of the timeline that E-Home's model can make shows at its field with the
	 * controller's reason (homecontrol <code>spec/rules.md</code> 10.1), as a warning; the image build
	 * refuses the same.
	 */
	public void testRefusalsAtTheField() throws Exception {
		TLObject point = RuleFunctions.objects(_workday, "points").get(1);
		RuleForm form = new RuleForm(point);
		assertEquals(List.of(), form.warnings("time"));
		form.set("sun", sun("sunset"));
		assertWarning(form, "sun", "A switching point has a clock time or a sun event, not both.");
		form.set("time", null);
		assertEquals(List.of(), form.warnings("sun"));
		form.set("sun", null);
		assertWarning(form, "time", "A switching point needs a clock time or a sun event.");
		form.set("time", "08:00");
		form.set("offset", "1h");
		assertWarning(form, "offset", "\"offset\" is only for a switching point at a sun event.");
		form.set("time", null);
		form.set("sun", sun("sunset"));
		assertEquals(List.of(), form.warnings("offset"));
		form.set("offset", "13h");
		assertWarning(form, "offset", "The offset must be whole seconds from -12 h to 12 h.");
		form.set("offset", "2h");
		form.set("notBefore", "22:00");
		form.set("notAfter", "21:00");
		assertWarning(form, "notBefore", "The earliest time 22:00:00 is after the latest time 21:00:00.");
		form.set("notAfter", "23:00");
		assertEquals(List.of(), form.warnings("notBefore"));
		form.set("state", null);
		assertFalse("A point needs its state.", form.errors("state").isEmpty());

		RuleForm planForm = new RuleForm(_weekend);
		planForm.set("identifier", "workday");
		assertWarning(planForm, "identifier", "The plan id \"workday\" is used twice.");
		planForm.set("identifier", "week end");
		assertWarning(planForm, "identifier", "The plan id \"week end\" is not 1 to 24 characters of A-Z a-z 0-9 _ -.");

		RuleForm stateForm = new RuleForm(_comfort);
		stateForm.set("label", text("x".repeat(64), "y"));
		assertEquals(1, stateForm.warnings("label").size());

		// Limits and the timeline as a whole, stored: at the field adjustable of the timeline, refused by the image.
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (int i = 0; i < 15; i++) {
				point(_weekend, String.format(Locale.ROOT, "%02d:15", Integer.valueOf(i)), _night);
			}
			tx.commit();
		}
		assertStored(_weekend, "identifier", "A day plan has more than 16 switching points.");
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		ImageReport report = image.validate();
		assertFalse(report.isValid());
		assertEquals("rules[0].timeline.plans[1].points", report.getRefusals().get(0).path());

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			List<TLObject> points = RuleFunctions.objects(_weekend, "points");
			_weekend.setPoints(List.of((TimelinePoint) points.get(0), (TimelinePoint) points.get(1)));
			for (TLObject extra : points.subList(2, points.size())) {
				extra.tDelete();
			}
			tx.commit();
		}

		// Eight plans cover every day: accepted; a day without plan needs a ninth, empty plan: refused
		// at the timeline (haumacher/ehome #251).
		List<TLObject> extra = new ArrayList<>();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (int i = 0; i < 6; i++) {
				extra.add(RuleFunctions.create(_timeline, "plans", runtime("TimelinePlan")));
				((TimelinePlan) extra.get(i)).setLabel(text("Extra", "Extra"));
			}
			tx.commit();
		}
		assertNull(RuleExport.fieldProblem(_timeline, "adjustable", Boolean.TRUE, false));
		assertTrue(RuntimeImage.build(_project, 1, NOW).validate().isValid());
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_workday.setDays(days("tuesday", "wednesday", "thursday", "friday"));
			tx.commit();
		}
		assertStored(_timeline, "adjustable",
			"The timeline has 8 day plans and days without a plan, which get an empty plan of their own: more than 8 day plans.");
		assertFalse(RuntimeImage.build(_project, 1, NOW).validate().isValid());
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (TLObject plan : extra) {
				plan.tDelete();
			}
			tx.commit();
		}
		assertNull("Seven plans and the empty one: accepted.",
			RuleExport.fieldProblem(_timeline, "adjustable", Boolean.TRUE, false));

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			// Without states a rule may have no timeline.
			for (TLObject plan : RuleFunctions.objects(_timeline, "plans")) {
				for (TLObject planPoint : RuleFunctions.objects(plan, "points")) {
					planPoint.tDelete();
				}
			}
			for (TLObject state : List.of(_comfort, _standby, _night)) {
				state.tDelete();
			}
			tx.commit();
		}
		assertStored(_timeline, "adjustable", "A timeline is given in a rule without states.");
	}

	/**
	 * haumacher/ehome #251: a day without plan is a day without switching. A timeline with a plan on
	 * Monday alone exports an empty plan as the controller's default and the Monday assignment; a plan
	 * without days is kept without assignment; the image is valid; the timeline names the days without
	 * switching; the simulation keeps Monday's last state through Tuesday; the import of the image gives
	 * the same plans with the same days and drops the empty default plan.
	 */
	public void testDayWithoutPlan() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_workday.setDays(days("monday"));
			_weekend.setDays(Set.of());
			tx.commit();
		}
		assertEquals(List.of(weekday("tuesday"), weekday("wednesday"), weekday("thursday"), weekday("friday"),
			weekday("saturday"), weekday("sunday")), List.copyOf(_timeline.getUnplannedDays()));
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		ImageReport report = image.validate();
		assertTrue(report.toString(), report.isValid());
		Map<?, ?> rule = (Map<?, ?>) ((List<?>) image.getJson().get("rules")).get(0);
		Map<?, ?> timeline = (Map<?, ?>) rule.get("timeline");
		List<?> plans = (List<?>) timeline.get("plans");
		assertEquals(3, plans.size());
		Map<?, ?> none = (Map<?, ?>) plans.get(2);
		assertEquals("none", none.get("id"));
		assertEquals(List.of(), none.get("points"));
		assertEquals(Map.of("en", "No switching", "de", "Kein Schaltpunkt"), none.get("label"));
		assertEquals(Json.write(List.of(Map.of("plan", "none"), Map.of("days", List.of(1L), "plan", "workday"))),
			Json.write(normalizeOrder(timeline.get("assignments"))));

		// Booted Monday 05:00 local: night from the Monday before (22:00); comfort at 06:00; Tuesday has
		// no plan, so night from Monday 22:00 holds through it.
		Simulation simulation = new Simulation(image.getJson(), NOW.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			assertEquals("night", simulation.state("heating"));
			simulation.advance(3600_000L);
			assertEquals("comfort", simulation.state("heating"));
			// Tuesday 12:00 local.
			simulation.advance(30 * 3600_000L);
			assertEquals("night", simulation.state("heating"));
		} finally {
			simulation.close();
		}

		Map<String, Object> copy = mutable(Json.parse(Json.write(rule), 100));
		copy.put("id", "heatingCopy");
		RuleImport importer = new RuleImport();
		Rule imported;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			imported = (Rule) importer.importRules(_project, List.of(copy)).get(0);
			tx.commit();
		}
		assertEquals(List.of(), importer.getNotes());
		List<TLObject> importedPlans = RuleFunctions.objects(imported.getTimeline(), "plans");
		assertEquals("The empty default plan is dropped.", 2, importedPlans.size());
		assertEquals(days("monday"), ((TimelinePlan) importedPlans.get(0)).getDays());
		assertEquals("A plan without days is kept.", Set.of(), ((TimelinePlan) importedPlans.get(1)).getDays());
	}

	/**
	 * haumacher/ehome #251: the import of the heating image gives the default plan the days no other
	 * assignment names (Monday to Friday) and the weekend its days; a weekday two assignments name is
	 * refused.
	 */
	public void testImportDefaultGetsRemainingDays() throws Exception {
		Map<String, Object> fixture = mutable(Json.parse(Files.readString(FIXTURE.toPath(), StandardCharsets.UTF_8), 100));
		Map<String, Object> rule = mutable(((List<?>) fixture.get("rules")).get(0));
		rule.put("id", "heatingImported");
		RuleImport importer = new RuleImport();
		Rule imported;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			imported = (Rule) importer.importRules(_project, List.of(rule)).get(0);
			tx.commit();
		}
		assertEquals(List.of(), importer.getNotes());
		List<TLObject> plans = RuleFunctions.objects(imported.getTimeline(), "plans");
		assertEquals(days("monday", "tuesday", "wednesday", "thursday", "friday"), ((TimelinePlan) plans.get(0)).getDays());
		assertEquals(days("saturday", "sunday"), ((TimelinePlan) plans.get(1)).getDays());
		assertEquals(List.of(), List.copyOf(((RuleTimeline) imported.getTimeline()).getUnplannedDays()));

		// A weekday named twice, which the controller refuses, cannot be kept at the plans: refused.
		Map<String, Object> timeline = mutable(rule.get("timeline"));
		timeline.put("assignments", List.of(Map.of("plan", "workday"), Map.of("days", List.of(6L, 7L), "plan", "weekend"),
			Map.of("days", List.of(7L), "plan", "workday")));
		rule.put("timeline", timeline);
		rule.put("id", "heatingTwice");
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			new RuleImport().importRules(_project, List.of(rule));
			fail("A weekday assigned twice is refused.");
		} catch (com.top_logic.util.error.TopLogicException ex) {
			assertTrue(Resources.getInstance().getString(ex.getErrorKey()), Resources.getInstance()
				.getString(ex.getErrorKey()).contains("weekday 7 is assigned twice"));
		}
	}

	/**
	 * haumacher/ehome #251: every day has a plan, but Monday's plan has no points: a plan with points
	 * is the default, so the import (which drops an empty default) gives back the same plans and days.
	 */
	public void testEmptyMondayPlanRoundTrip() throws Exception {
		TimelinePlan free;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			free = (TimelinePlan) RuleFunctions.create(_timeline, "plans", runtime("TimelinePlan"));
			free.setIdentifier("free");
			free.setLabel(text("Free", "Frei"));
			free.setDays(days("monday"));
			tx.commit();
		}
		assertEquals("Monday is taken from the workday.", days("tuesday", "wednesday", "thursday", "friday"),
			_workday.getDays());
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		assertTrue(image.validate().toString(), image.validate().isValid());
		Map<?, ?> rule = (Map<?, ?>) ((List<?>) image.getJson().get("rules")).get(0);
		Map<?, ?> timeline = (Map<?, ?>) rule.get("timeline");
		assertEquals("No empty plan: every day has a plan.", 3, ((List<?>) timeline.get("plans")).size());
		assertEquals("workday", ((Map<?, ?>) ((List<?>) timeline.get("assignments")).get(0)).get("plan"));

		Map<String, Object> copy = mutable(Json.parse(Json.write(rule), 100));
		copy.put("id", "heatingFree");
		RuleImport importer = new RuleImport();
		Rule imported;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			imported = (Rule) importer.importRules(_project, List.of(copy)).get(0);
			tx.commit();
		}
		List<TLObject> plans = RuleFunctions.objects(imported.getTimeline(), "plans");
		assertEquals(3, plans.size());
		assertEquals(days("tuesday", "wednesday", "thursday", "friday"), ((TimelinePlan) plans.get(0)).getDays());
		assertEquals(days("saturday", "sunday"), ((TimelinePlan) plans.get(1)).getDays());
		assertEquals(days("monday"), ((TimelinePlan) plans.get(2)).getDays());
	}

	/**
	 * haumacher/ehome #251: in the plan's form a day chosen before the save belongs to the plan edited,
	 * so the field checks see the timeline as it will be stored.
	 */
	public void testFormTakesDay() throws Exception {
		RuleForm form = new RuleForm(_weekend);
		form.set("days", List.of(weekday("saturday"), weekday("sunday"), weekday("monday")));
		assertEquals(List.of(), form.warnings("identifier"));
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_weekend.setDays(days("saturday", "sunday", "monday"));
			tx.commit();
		}
		assertEquals(days("tuesday", "wednesday", "thursday", "friday"), _workday.getDays());
		Map<?, ?> rule = (Map<?, ?>) ((List<?>) RuntimeImage.build(_project, 1, NOW).getJson().get("rules")).get(0);
		Map<?, ?> timeline = (Map<?, ?>) rule.get("timeline");
		assertEquals(Json.write(List.of(Map.of("plan", "weekend"), Map.of("days", List.of(2L, 3L, 4L, 5L), "plan", "workday"))),
			Json.write(normalizeOrder(timeline.get("assignments"))));
	}

	/**
	 * The migration of haumacher/ehome #251: the startup action gives each plan the days its
	 * assignments had (kept by the SQL as flex attributes) and the default's plan every day no other
	 * assignment names; the SQL keeps them from the tables of the database's layout.
	 */
	public void testMigration() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_workday.setDays(Set.of());
			_weekend.setDays(Set.of());
			((KnowledgeItem) _workday.tHandle()).setAttributeValue(TimelineDaysMigration.DEFAULT, Long.valueOf(1));
			((KnowledgeItem) _weekend.tHandle()).setAttributeValue(TimelineDaysMigration.PREFIX + "saturday", Long.valueOf(1));
			((KnowledgeItem) _weekend.tHandle()).setAttributeValue(TimelineDaysMigration.PREFIX + "sunday", Long.valueOf(1));
			tx.commit();
		}
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			assertEquals(2, TimelineDaysMigration.migrate(_timeline));
			tx.commit();
		}
		assertEquals(days("monday", "tuesday", "wednesday", "thursday", "friday"), _workday.getDays());
		assertEquals(days("saturday", "sunday"), _weekend.getDays());
		assertNull(((KnowledgeItem) _workday.tHandle()).getAttributeValue(TimelineDaysMigration.DEFAULT));
		assertNull(((KnowledgeItem) _weekend.tHandle()).getAttributeValue(TimelineDaysMigration.PREFIX + "sunday"));
		Map<String, Object> expected = mutable(Json.parse(Files.readString(FIXTURE.toPath(), StandardCharsets.UTF_8), 100));
		Map<?, ?> rule = (Map<?, ?>) ((List<?>) RuntimeImage.build(_project, 1, NOW).getJson().get("rules")).get(0);
		assertEquals(Json.write(normalize(((Map<?, ?>) ((List<?>) expected.get("rules")).get(0)).get("timeline"))),
			Json.write(normalize(rule.get("timeline"))));

		try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:issue251", "sa", "");
				Statement statement = connection.createStatement()) {
			long max = Long.MAX_VALUE;
			statement.execute("CREATE TABLE FLEX_DATA (TYPE VARCHAR(70) NOT NULL, IDENTIFIER BIGINT NOT NULL,"
				+ " REV_MAX BIGINT NOT NULL, ATTR VARCHAR(254) NOT NULL, REV_MIN BIGINT NOT NULL, DATA_TYPE TINYINT,"
				+ " LONG_DATA BIGINT, DOUBLE_DATA DOUBLE PRECISION, VARCHAR_DATA VARCHAR(254), CLOB_DATA CLOB,"
				+ " BLOB_DATA BLOB, PRIMARY KEY (TYPE, IDENTIFIER, REV_MAX, ATTR))");
			statement.execute("CREATE TABLE GENERIC_OBJECT (IDENTIFIER BIGINT NOT NULL, REV_MAX BIGINT NOT NULL,"
				+ " REV_MIN BIGINT NOT NULL, T_TYPE_ID BIGINT)");
			statement.execute("CREATE TABLE META_ELEMENT (IDENTIFIER BIGINT NOT NULL, REV_MAX BIGINT NOT NULL,"
				+ " NAME VARCHAR(150), MODULE_ID BIGINT)");
			statement.execute("CREATE TABLE TL_MODULE (IDENTIFIER BIGINT NOT NULL, REV_MAX BIGINT NOT NULL, NAME VARCHAR(150))");
			statement.execute("CREATE TABLE META_ATTRIBUTE (IDENTIFIER BIGINT NOT NULL, REV_MAX BIGINT NOT NULL,"
				+ " NAME VARCHAR(150), OWNER_ID BIGINT)");
			statement.execute("CREATE TABLE HAS_WRAPPER_ATT_VALUE (IDENTIFIER BIGINT NOT NULL, REV_MAX BIGINT NOT NULL,"
				+ " REV_MIN BIGINT NOT NULL, SOURCE_ID BIGINT, DEST_ID BIGINT, META_ATTRIBUTE_ID BIGINT)");
			statement.execute("CREATE TABLE FAST_LIST_ELT (IDENTIFIER BIGINT NOT NULL, REV_MAX BIGINT NOT NULL, NAME VARCHAR(150))");
			// Module 1, types 10 (TimelineAssignment) and 11 (WeeklySchedule, also with days), parts plan
			// 20 and days 21 of the assignment, days 22 of the schedule; weekdays 31 (monday) .. 37 (sunday).
			statement.execute("INSERT INTO TL_MODULE VALUES (1, " + max + ", 'ehome.runtime')");
			statement.execute("INSERT INTO META_ELEMENT VALUES (10, " + max + ", 'TimelineAssignment', 1),"
				+ " (11, " + max + ", 'WeeklySchedule', 1)");
			statement.execute("INSERT INTO META_ATTRIBUTE VALUES (20, " + max + ", 'plan', 10), (21, " + max + ", 'days', 10),"
				+ " (22, " + max + ", 'days', 11)");
			String[] names = { "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday" };
			for (int i = 0; i < names.length; i++) {
				statement.execute("INSERT INTO FAST_LIST_ELT VALUES (" + (31 + i) + ", " + max + ", '" + names[i] + "')");
			}
			// Plans 100 (workday) and 101 (weekend); assignment 200 the default of 100, 201 Saturday and
			// Sunday for 101, 202 an assignment of an earlier revision; schedule 300 with Monday.
			statement.execute("INSERT INTO GENERIC_OBJECT VALUES (100, " + max + ", 5, 99), (101, " + max + ", 6, 99),"
				+ " (200, " + max + ", 7, 10), (201, " + max + ", 7, 10), (202, 8, 7, 10), (300, " + max + ", 7, 11)");
			statement.execute("INSERT INTO HAS_WRAPPER_ATT_VALUE VALUES (400, " + max + ", 7, 200, 100, 20),"
				+ " (401, " + max + ", 7, 201, 101, 20), (402, " + max + ", 7, 201, 36, 21), (403, " + max + ", 7, 201, 37, 21),"
				+ " (404, 8, 7, 202, 100, 20), (405, 8, 7, 202, 31, 21), (406, " + max + ", 7, 300, 31, 22)");
			String script = Files.readString(new File(
				"src/main/webapp/WEB-INF/kbase/migration/ehome/Issue_251_Plan_weekdays_scripts/stashDays.h2.sql")
				.toPath(), StandardCharsets.UTF_8);
			for (String sql : script.replaceAll("(?m)^--.*$", "").split(";")) {
				if (!sql.isBlank()) {
					statement.execute(sql);
				}
			}
			List<String> rows = new ArrayList<>();
			try (ResultSet result = statement.executeQuery("SELECT TYPE, IDENTIFIER, ATTR, REV_MIN, DATA_TYPE, LONG_DATA"
				+ " FROM FLEX_DATA ORDER BY IDENTIFIER, ATTR")) {
				while (result.next()) {
					rows.add(result.getString(1) + " " + result.getLong(2) + " " + result.getString(3) + " " + result.getLong(4)
						+ " " + result.getInt(5) + " " + result.getLong(6));
				}
			}
			assertEquals(List.of("GenericObject 100 issue251.default 5 11 1", "GenericObject 101 issue251.saturday 6 11 1",
				"GenericObject 101 issue251.sunday 6 11 1"), rows);
		}
	}

	/** The assignments with their members in a fixed order. */
	private static Object normalizeOrder(Object assignments) {
		List<Object> result = new ArrayList<>();
		for (Object assignment : (List<?>) assignments) {
			result.add(new java.util.TreeMap<>((Map<?, ?>) assignment));
		}
		return result;
	}

	/**
	 * The datapoint of a rule's state: named by the rule and "state", the choices by the states'
	 * labels; a rule triggers on it and a page shows it (both build and export); the simulation starts
	 * in the state due at its start and follows the timeline; a rule may not write it, nor reference
	 * its own; a parameter "state" is refused.
	 */
	public void testStateDatapoint() throws Exception {
		TLObject state = StateDatapoints.of(_rule);
		assertEquals("rule/heating/state", Pages.imageId(state));
		assertEquals("enumeration", Pages.valueType(state));
		assertEquals("Heating program: state (rule/heating/state)", DatapointNames.name(state));
		assertSame(state, RuleReferences.datapoints(_project).get("rule/heating/state"));
		assertTrue(Pages.datapoints(_project).contains(state));

		TLObject follow;
		TLObject lamp;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			ApplicationDatapoint created =
				(ApplicationDatapoint) RuleFunctions.create(_project, "applicationDatapoints", runtime("ApplicationDatapoint"));
			created.setIdentifier("comfort.lamp");
			lamp = created;
			Rule rule = (Rule) RuleFunctions.create(_project, "rules", runtime("Rule"));
			rule.setNameKey(ResKey.text("follow"));
			rule.setIdentifier("follow");
			follow = rule;
			TLObject reaction = RuleFunctions.create(follow, "reactions", runtime("Reaction"));
			((DatapointTrigger) RuleFunctions.create(reaction, "triggers", runtime("DatapointTrigger")))
				.setDatapoint((ProjectDatapoint) state);
			WriteAction write = (WriteAction) RuleFunctions.create(reaction, "actions", runtime("WriteAction"));
			write.setDatapoint(created);
			write.setValue("@\"rule/heating/state\" == 0");
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		assertTrue(image.validate().toString(), image.validate().isValid());

		// Booted Monday 05:00 local: the program enters night (Sunday's 23:00) with its entry actions.
		Simulation simulation = new Simulation(image.getJson(), NOW.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			assertEquals("night", simulation.state("heating"));
			assertEquals("2", String.valueOf(simulation.value("rule/heating/state")).replaceAll("[^0-9]", ""));
			simulation.advance(3600_000L);
			assertEquals("comfort", simulation.state("heating"));
			assertTrue(simulation.timeline().stream().anyMatch(e -> e.text().equals("timeline: switching point to comfort")));
			assertEquals("true", String.valueOf(simulation.value("comfort.lamp")).replaceAll("[^a-z]", "").replace("boolean", ""));
		} finally {
			simulation.close();
		}

		// A write to the state and the rule's own reference are refused at their fields.
		TLObject write = RuleFunctions.objects(RuleFunctions.objects(follow, "reactions").get(0), "actions").get(0);
		RuleForm writeForm = new RuleForm(write);
		writeForm.set("datapoint", state);
		assertWarning(writeForm, "datapoint",
			"The datapoint Heating program: state (rule/heating/state) is the state of a rule: no rule writes it.");
		TLObject parameter;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			parameter = RuleFunctions.create(_rule, "parameters", runtime("RuleParameter"));
			tx.commit();
		}
		RuleForm parameterForm = new RuleForm(parameter);
		parameterForm.set("identifier", "state");
		assertWarning(parameterForm, "identifier",
			"The parameter id \"state\" is reserved for the state datapoint of a rule with states.");
	}

	/**
	 * Review probe: a state that a switching point names cannot be deleted while the point names it
	 * (the point's state is mandatory): the commit is refused, and the image stays as it was.
	 */
	public void testProbeDeletedStateOfPoint() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_night.tDelete();
			tx.commit();
			fail("Deleting a state a switching point names must be refused.");
		} catch (com.top_logic.util.error.TopLogicException ex) {
			// Expected: constraints violated.
		}
		assertTrue(RuntimeImage.build(_project, 1, NOW).validate().isValid());
	}

	/** Review probe: the id of the state datapoint follows the rule's id, also on a page. */
	public void testProbeRenamedRule() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_rule.setIdentifier("heat2");
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		assertTrue(image.validate().toString(), image.validate().isValid());
		String json = Json.write(image.getJson());
		assertTrue(json, json.contains("\"rule/heat2/state\""));
		assertFalse(json, json.contains("rule/heating/state"));
	}

	/**
	 * Review probe: the rule loses its timeline and all its states while a page shows its state
	 * datapoint. The page's reference is not dropped silently: the image is refused with a reason.
	 */
	public void testProbeStatesRemovedWhilePageShowsState() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_timeline.tDelete();
			_rule.setInitialState(null);
			for (TLObject state : List.of(_comfort, _standby, _night)) {
				state.tDelete();
			}
			tx.commit();
		}
		ImageReport report = RuntimeImage.build(_project, 1, NOW).validate();
		String json = Json.write(RuntimeImage.build(_project, 1, NOW).getJson());
		assertTrue("Either the page still names the state and the image is refused, or the element is gone with a reason: "
			+ report + " " + json, !report.isValid());
	}

	/**
	 * haumacher/ehome #153: a write of 0 to a boolean datapoint warns at the value field, stored and in
	 * the create dialog; the field suggests <code>true</code> and <code>false</code>.
	 */
	public void testWriteIntegerToBooleanWarns() throws Exception {
		TLObject main;
		WriteAction write;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DatapointMainType mainType = (DatapointMainType) create("ehome.datapoint:DatapointMainType");
			mainType.setNumber(1);
			mainType.setExtId("TEST-TIMELINES-1");
			DatapointSubtype sw = (DatapointSubtype) create("ehome.datapoint:DatapointSubtype");
			sw.setNumber(1);
			sw.setExtId("TEST-TIMELINES-1-001");
			mainType.setSubtypes(List.of(sw));
			main = mainType;
			GroupAddress light = address("Light", 3, sw);
			Set<GroupAddressDefinition> addresses = new LinkedHashSet<>(_project.getGroupAddresses());
			addresses.add(light);
			_project.setGroupAddresses(addresses);
			write = (WriteAction) RuleFunctions.create(_comfort, "entry", runtime("WriteAction"));
			write.setDatapoint(light);
			write.setValue("true");
			tx.commit();
		}
		try {
			assertEquals(List.of("true", "false"), suggested(write, ""));
			assertEquals(List.of("false"), suggested(write, "f"));
			assertEquals(List.of(), suggested(write, "0"));
			RuleForm form = new RuleForm(write);
			assertEquals(List.of(), form.warnings("value"));
			form.set("value", "0");
			assertEquals(1, form.warnings("value").size());

			// The same in the create dialog: a draft of a new entry action.
			TLObject draft = de.haumacher.ehome.runtime.RuleDrafts.draft(_standby, "entry", runtime("WriteAction"));
			RuleForm dialog = new RuleForm(draft);
			dialog.set("datapoint", write.getDatapoint());
			dialog.set("value", "1");
			assertEquals(1, dialog.warnings("value").size());
		} finally {
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				write.tDelete();
				tx.commit();
			}
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				main.tDelete();
				tx.commit();
			}
		}
	}

	/**
	 * A deploy that removes a state the timeline deployed last names warns that an inhabitant's
	 * timeline naming it would be dropped.
	 */
	public void testRemovedStateWarns() throws Exception {
		Map<String, Object> stored = RuntimeImage.build(_project, 1, NOW).getJson();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (TLObject point : RuleFunctions.objects(_workday, "points")) {
				if (((TimelinePoint) point).getState() == _standby) {
					((TimelinePoint) point).setState(_comfort);
				}
			}
			_standby.tDelete();
			tx.commit();
		}
		Map<String, Object> next = RuntimeImage.build(_project, 2, NOW).getJson();
		List<String> warnings = ImageComparison.droppedTimelines(stored.get("rules"), next.get("rules"));
		assertEquals(warnings.toString(), 1, warnings.size());
		assertTrue(warnings.get(0), warnings.get(0).contains("standby"));
		assertEquals(List.of(), ImageComparison.droppedTimelines(next.get("rules"), next.get("rules")));
	}

	/** The texts the value field of the part suggests for the given input. */
	private static List<Object> suggested(TLObject part, String text) {
		List<Object> result = new ArrayList<>();
		for (Object entry : RuleFunctions.suggestions(part, text, text.length())) {
			result.add(((Map<?, ?>) entry).get("text"));
		}
		return result;
	}

	/** The stored object's field shows the controller's refusal. */
	private static void assertStored(TLObject obj, String attribute, String text) {
		ResKey problem = RuleExport.fieldProblem(obj, attribute, obj.tValueByName(attribute), false);
		assertNotNull(attribute, problem);
		String message = Resources.getInstance().getString(problem);
		assertTrue(message, message.contains(text));
	}

	private static void assertWarning(RuleForm form, String attribute, String text) {
		List<String> warnings = form.warnings(attribute);
		assertEquals(attribute + ": " + warnings, 1, warnings.size());
		assertTrue(warnings.get(0), warnings.get(0).contains(text));
	}

	private RuleState state(String id, ResKey label, String mode) {
		RuleState result = (RuleState) RuleFunctions.create(_rule, "states", runtime("RuleState"));
		result.setIdentifier(id);
		result.setLabel(label);
		for (GroupAddress address : List.of(_living, _bedroom)) {
			WriteAction write = (WriteAction) RuleFunctions.create(result, "entry", runtime("WriteAction"));
			write.setDatapoint(address);
			write.setValue(mode);
		}
		return result;
	}

	private static TimelinePoint point(TLObject plan, String time, RuleState state) {
		TimelinePoint result = (TimelinePoint) RuleFunctions.create(plan, "points", runtime("TimelinePoint"));
		result.setTime(time);
		result.setState(state);
		return result;
	}

	private static GroupAddress address(String name, int sub, TLObject type) {
		GroupAddress address = (GroupAddress) create("ehome.logical:GroupAddress");
		address.setName(name);
		address.setAddress(new GA((1 << 11) | (4 << 8) | sub, GroupAddressStyle.ThreeLevel));
		address.setDatapointTypes(List.of((DatapointType) type));
		address.setRuntimeWritable(Boolean.TRUE);
		return address;
	}

	/** Numbers compared as numbers, maps by their keys. */
	private static Object normalize(Object value) {
		if (value instanceof Number number) {
			return Double.valueOf(number.doubleValue());
		}
		if (value instanceof Map<?, ?> map) {
			Map<Object, Object> result = new java.util.TreeMap<>();
			map.forEach((k, v) -> result.put(k, normalize(v)));
			return result;
		}
		if (value instanceof Collection<?> list) {
			List<Object> result = new ArrayList<>();
			for (Object element : list) {
				result.add(normalize(element));
			}
			return result;
		}
		return value;
	}

	@SuppressWarnings("unchecked")
	private static <T> T mutable(Object json) {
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
		return (T) json;
	}

	private static ResKey text(String en, String de) {
		return ResKey.builder().add(Locale.ENGLISH, en).add(Locale.GERMAN, de).build();
	}

	private static TLClassifier weekday(String name) {
		return ((TLEnumeration) TLModelUtil.findType("ehome.runtime:Weekday")).getClassifier(name);
	}

	private static Set<TLClassifier> days(String... names) {
		Set<TLClassifier> result = new LinkedHashSet<>();
		for (String name : names) {
			result.add(weekday(name));
		}
		return result;
	}

	private static Object sun(String name) {
		return ((TLEnumeration) TLModelUtil.findType("ehome.runtime:SunEvent")).getClassifier(name);
	}

	private static TLObject create(String type) {
		return ModelService.getInstance().getFactory().createObject((TLClass) TLModelUtil.findType(type));
	}

	private static TLClass runtime(String name) {
		return (TLClass) TLModelUtil.findType("ehome.runtime:" + name);
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestTimelines.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE,
			StateDatapoints.Module.INSTANCE, PlanDays.Module.INSTANCE));
	}

}
