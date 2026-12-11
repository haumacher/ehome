/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.runtime;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import junit.framework.Test;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;

import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLEnumeration;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.ApplicationDatapoint;
import de.haumacher.ehome.model.runtime.DecisionInput;
import de.haumacher.ehome.model.runtime.DecisionOutput;
import de.haumacher.ehome.model.runtime.DecisionRow;
import de.haumacher.ehome.model.runtime.DecisionTable;
import de.haumacher.ehome.model.runtime.ExternalBinding;
import de.haumacher.ehome.model.runtime.ExternalSource;
import de.haumacher.ehome.model.runtime.Rule;
import de.haumacher.ehome.rules.DatapointModel.CommandStatus;
import de.haumacher.ehome.rules.ParameterStore;
import de.haumacher.ehome.rules.Val;
import de.haumacher.ehome.runtime.DatapointNames;
import de.haumacher.ehome.runtime.DecisionCellCleanup;
import de.haumacher.ehome.runtime.DecisionTables;
import de.haumacher.ehome.runtime.Deployer;
import de.haumacher.ehome.runtime.ExternalSources;
import de.haumacher.ehome.runtime.I18NConstants;
import de.haumacher.ehome.runtime.ImageReport;
import de.haumacher.ehome.runtime.ImageValidator;
import de.haumacher.ehome.runtime.Json;
import de.haumacher.ehome.runtime.PlanDays;
import de.haumacher.ehome.runtime.RuleFunctions;
import de.haumacher.ehome.runtime.RuleImport;
import de.haumacher.ehome.runtime.RuntimeImage;
import de.haumacher.ehome.runtime.StateDatapoints;
import de.haumacher.ehome.runtime.binary.ImageCompiler;
import de.haumacher.ehome.runtime.binary.ImageDecoder;
import de.haumacher.ehome.simulation.ProjectSimulation;
import de.haumacher.ehome.simulation.Simulation;

/**
 * External values (haumacher/ehome #252, homecontrol <code>spec/external-values.md</code>): the
 * weather forecast and other HTTP JSON sources whose values feed application datapoints.
 *
 * <p>
 * A project with the preset source <code>weather</code> binding <code>cloud_cover</code> and
 * <code>temperature</code> to two application datapoints and a URL source <code>pv</code> with a JSON
 * path, a scale and a unit: the image's member <code>external</code>, its binary sections, the
 * homecontrol fixture <code>image-external.json</code>, the refusals of the specification at the field
 * and in the image, the deployment to a controller by its format, the import of the member and a
 * decision table (#249) over the cloud cover in the simulation. Budget: under 5 s (one project built
 * without an ETS import).
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestExternalValues extends BasicTestCase {

	private static final Instant NOW = Instant.parse("2026-07-15T10:00:00Z");

	private Project _project;

	private ApplicationDatapoint _clouds;

	private ApplicationDatapoint _temperature;

	private ApplicationDatapoint _power;

	private ApplicationDatapoint _blind;

	private ExternalSource _weather;

	private ExternalBinding _cloudBinding;

	private ExternalSource _pv;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_project = (Project) create("ehome.project:Project");
			_project.setName("External values");
			_project.setExtId("external-values");
			_project.setTimeZone("CET-1CEST,M3.5.0,M10.5.0/3");
			_clouds = datapoint("wetter.bewoelkung", "real");
			_clouds.setPersist(true);
			_temperature = datapoint("wetter.temperatur", "real");
			_power = datapoint("pv.leistung", "real");
			_blind = datapoint("rollo", "unsigned");
			_blind.setInitial("42");

			_weather = (ExternalSource) RuleFunctions.create(_project, "externalSources", runtime("ExternalSource"));
			_cloudBinding = binding(_weather, _clouds);
			_cloudBinding.setVariable(variable("cloudCover"));
			binding(_weather, _temperature);

			_pv = (ExternalSource) RuleFunctions.create(_project, "externalSources", runtime("ExternalSource"));
			_pv.setIdentifier("pv");
			_pv.setKind(classifier("ExternalSourceKind", "url"));
			_pv.setUrl("http://pv.example/api/status.json");
			_pv.setInterval(300);
			ExternalBinding power = binding(_pv, _power);
			power.setPath("inverters[0].ac.power");
			power.setScale(Double.valueOf(0.001));
			power.setUnit("kW");
			tx.commit();
		}
	}

	@Override
	protected void tearDown() throws Exception {
		SharedData.deleteProjects(List.of(_project));
		super.tearDown();
	}

	/**
	 * The defaults of a new source and binding: the weather forecast named <code>weather</code>, every
	 * 900 s, a binding of the temperature.
	 */
	public void testDefaults() {
		assertEquals("weather", _weather.getIdentifier());
		assertTrue(ExternalSources.isPreset(_weather));
		assertEquals(900, _weather.getInterval());
		assertEquals("temperature", _weather.getBindings().get(1).getVariable().getName());
	}

	/**
	 * The image: the member <code>external</code> in the form of the specification, the datapoints
	 * the sources feed without <code>virtual</code> and without an initial value, the others as before;
	 * the binary sections decode to the same member.
	 */
	public void testExport() throws Exception {
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		ImageReport report = image.validate();
		assertTrue(report.toString(), report.isValid());
		assertEquals(Json.parse("{\"sources\": ["
			+ "{\"id\": \"weather\", \"preset\": \"open-meteo\", \"interval\": 900, \"bindings\": ["
			+ "{\"datapoint\": \"wetter.bewoelkung\", \"variable\": \"cloud_cover\"},"
			+ "{\"datapoint\": \"wetter.temperatur\", \"variable\": \"temperature\"}]},"
			+ "{\"id\": \"pv\", \"url\": \"http://pv.example/api/status.json\", \"interval\": 300, \"bindings\": ["
			+ "{\"datapoint\": \"pv.leistung\", \"path\": \"inverters[0].ac.power\", \"scale\": 0.001, \"unit\": \"kW\"}]}]}",
			100), image.getJson().get("external"));

		Map<?, ?> clouds = datapoint(image.getJson(), "wetter.bewoelkung");
		assertEquals(Json.parse("{\"id\": \"wetter.bewoelkung\", \"type\": \"real\", \"persist\": true}", 100), clouds);
		Map<?, ?> blind = datapoint(image.getJson(), "rollo");
		assertEquals(Map.of(), blind.get("virtual"));
		assertEquals(Long.valueOf(42), blind.get("initial"));

		Map<String, Object> decoded = ImageDecoder.decode(image.compile(null));
		assertEquals(normalized(image.getJson().get("external")), normalized(decoded.get("external")));
	}

	/**
	 * The fixture of the specification (homecontrol <code>spec/fixtures/external/image-external.json</code>)
	 * in an image declaring its datapoints: valid, and the binary sections decode to the member as it
	 * stands. The corpus has no compiled image of it.
	 */
	public void testFixture() throws Exception {
		Object external = Json.parse(Files.readString(
			new File("src/test/fixtures/homecontrol/external/image-external.json").toPath(), StandardCharsets.UTF_8), 100);
		Map<String, Object> image = new LinkedHashMap<>();
		image.put("image", Json.parse("{\"schemaVersion\": \"1.7\", \"projectId\": \"external\", \"revision\": 0}", 100));
		List<Object> datapoints = new ArrayList<>();
		for (String[] dp : new String[][] { { "weather.temperature", "real" }, { "weather.humidity", "unsigned" },
			{ "weather.wind", "real" }, { "weather.code", "enumeration" }, { "weather.temperature_3h", "real" },
			{ "weather.rain_1h", "real" }, { "pv.power", "real" }, { "pv.online", "boolean" } }) {
			datapoints.add(Map.of("id", dp[0], "type", dp[1]));
		}
		image.put("datapoints", datapoints);
		image.put("external", external);
		ImageReport report = ImageValidator.validate(Json.write(image));
		assertTrue(report.toString(), report.isValid());
		Map<String, Object> decoded = ImageDecoder.decode(ImageCompiler.compile(image));
		assertEquals(external, normalized(decoded.get("external")));
	}

	/**
	 * The refusals of the specification, each at its field and in the image at the object of the
	 * project: 9 sources, an interval of 100 s, a datapoint bound twice, the cloud cover bound to a
	 * boolean datapoint, a writable datapoint, a URL and a path the controller refuses, an id that is
	 * none.
	 */
	public void testProblems() throws Exception {
		assertNull(problem(_weather, "identifier"));
		assertNull(problem(_cloudBinding, "datapoint"));

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_weather.setInterval(100);
			tx.commit();
		}
		assertEquals(I18NConstants.EXTERNAL_INTERVAL__MIN_MAX.fill(Integer.valueOf(300), Integer.valueOf(86400)),
			problem(_weather, "interval"));
		assertRefused("external.sources[0].interval", _weather);

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_weather.setInterval(900);
			_weather.getBindings().get(1).setDatapoint(_clouds);
			tx.commit();
		}
		ResKey twice = I18NConstants.EXTERNAL_DATAPOINT_TWICE__DATAPOINT.fill(DatapointNames.name(_clouds));
		assertEquals(twice, problem(_weather.getBindings().get(1), "datapoint"));
		ImageReport.Refusal refusal = assertRefused("external.sources[0].bindings[1].datapoint", _weather.getBindings().get(1));
		assertTrue(refusal.reason(), refusal.reason().contains("bound twice"));

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_weather.getBindings().get(1).setDatapoint(_temperature);
			_clouds.setType(classifier("DatapointValueType", "boolean"));
			tx.commit();
		}
		assertEquals(I18NConstants.EXTERNAL_DATAPOINT_TYPE__DATAPOINT_TYPE_TYPES.fill(DatapointNames.name(_clouds),
			"boolean", "real, unsigned"), problem(_cloudBinding, "datapoint"));
		assertRefused("external.sources[0].bindings[0].datapoint", _cloudBinding);

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_clouds.setType(classifier("DatapointValueType", "unsigned"));
			_clouds.setWritable(true);
			tx.commit();
		}
		assertEquals(I18NConstants.EXTERNAL_DATAPOINT_WRITABLE__DATAPOINT.fill(DatapointNames.name(_clouds)),
			problem(_cloudBinding, "datapoint"));
		assertRefused("external.sources[0].bindings[0].datapoint", _cloudBinding);

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_clouds.setWritable(false);
			_pv.setUrl("http://pv.example/{host}/status");
			_pv.getBindings().get(0).setPath("inverters..power");
			_weather.setIdentifier("wetter vorhersage");
			tx.commit();
		}
		assertEquals(I18NConstants.EXTERNAL_URL_PLACEHOLDER__PLACEHOLDERS.fill("{lat}, {lon}"), problem(_pv, "url"));
		assertEquals(I18NConstants.EXTERNAL_PATH_NAME, problem(_pv.getBindings().get(0), "path"));
		assertEquals(I18NConstants.EXTERNAL_ID_INVALID__ID.fill("wetter vorhersage"), problem(_weather, "identifier"));
		assertRefused("external.sources[1].url", _pv);
		assertRefused("external.sources[1].bindings[0].path", _pv.getBindings().get(0));
		assertRefused("external.sources[0].id", _weather);

		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_weather.setIdentifier("weather");
			_pv.setUrl("http://pv.example/api/status.json");
			_pv.getBindings().get(0).setPath("inverters[0].ac.power");
			for (int n = 3; n <= 9; n++) {
				ExternalSource source =
					(ExternalSource) RuleFunctions.create(_project, "externalSources", runtime("ExternalSource"));
				binding(source, datapoint("extra" + n, "real"));
			}
			tx.commit();
		}
		List<TLObject> sources = ExternalSources.of(_project);
		assertEquals(9, sources.size());
		assertNull(problem(sources.get(7), "identifier"));
		assertEquals(I18NConstants.EXTERNAL_TOO_MANY_SOURCES__COUNT_MAX.fill(Integer.valueOf(9), Integer.valueOf(8)),
			problem(sources.get(8), "identifier"));
		ImageReport report = RuntimeImage.build(_project, 1, NOW).validate();
		assertFalse(report.isValid());
		assertTrue(report.toString(), report.getRefusals().stream()
			.anyMatch(r -> r.path().equals("external.sources") && r.reason().contains("9 external sources, at most 8")));
	}

	/**
	 * Every controller with a firmware of the binary image (format 1.0 and newer) reads the sections
	 * <code>external.sources</code> and <code>external.bindings</code> (homecontrol
	 * <code>spec/runtime-image.md</code> 9.4, format 1.0): the sources raise no format, the image goes
	 * to a controller of the format its other members need; a controller that reports no format (a
	 * firmware reading JSON images) is refused with the reason.
	 */
	public void testDeploymentFormat() {
		Map<String, Object> json = RuntimeImage.build(_project, 1, NOW).getJson();
		String format = "1." + ImageCompiler.formatMinor(json);
		assertNull(Deployer.formatRefusal(format, "Haus", json));
		Map<String, Object> without = new LinkedHashMap<>(json);
		without.remove("external");
		assertEquals("The sources need no newer format.", ImageCompiler.formatMinor(without), ImageCompiler.formatMinor(json));
		assertEquals(I18NConstants.DEPLOY_REFUSED_NO_FORMAT__CONTROLLER.fill("Haus"), Deployer.formatRefusal(null, "Haus", json));
	}

	/**
	 * The member <code>external</code> of an image imported into a project without sources gives the
	 * same sources.
	 */
	public void testImport() throws Exception {
		Object exported = Json.parse(Json.write(RuntimeImage.build(_project, 1, NOW).getJson().get("external")), 100);
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (TLObject source : ExternalSources.of(_project)) {
				source.tDelete();
			}
			assertEquals(2, new RuleImport().importExternal(_project, exported).size());
			tx.commit();
		}
		assertEquals(Json.write(exported), Json.write(RuntimeImage.build(_project, 1, NOW).getJson().get("external")));
	}

	/**
	 * The datapoints the rules see name the source that feeds them.
	 */
	public void testDatapointList() {
		for (Object item : RuleFunctions.datapoints(_project)) {
			Map<?, ?> datapoint = (Map<?, ?>) item;
			if ("wetter.bewoelkung".equals(datapoint.get("id"))) {
				assertEquals(com.top_logic.util.Resources.getInstance().getString(
					I18NConstants.BINDING_EXTERNAL__SOURCE_VALUE.fill("weather", "cloud_cover")), datapoint.get("binding"));
				return;
			}
		}
		fail("No datapoint wetter.bewoelkung");
	}

	/**
	 * The owner's sun protection (#249) on the forecast: a decision table with a column over the cloud
	 * cover, "&lt; 30" → 50 %, otherwise 0 %. In the simulation the cloud cover is an input: until
	 * the first value the blind stays where it is; each value moves it. A command to the external value
	 * is refused, as on the controller.
	 */
	public void testDecisionTable() throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			Rule rule = (Rule) RuleFunctions.create(_project, "rules", runtime("Rule"));
			rule.setIdentifier("sonnenschutz");
			rule.setNameKey(ResKey.text("Sonnenschutz"));
			DecisionTable table = (DecisionTable) RuleFunctions.create(rule, "decisionTable", runtime("DecisionTable"));
			DecisionInput weather = (DecisionInput) RuleFunctions.create(table, "inputs", runtime("DecisionInput"));
			weather.setLabel(ResKey.text("Wetter"));
			weather.setExpression("@wetter.bewoelkung");
			DecisionOutput output = (DecisionOutput) RuleFunctions.create(table, "outputs", runtime("DecisionOutput"));
			output.setDatapoint(_blind);
			DecisionRow sunny = (DecisionRow) RuleFunctions.create(table, "rows", runtime("DecisionRow"));
			DecisionTables.setCellText(sunny, weather, "< 30");
			DecisionTables.setCellText(sunny, output, "50");
			DecisionRow otherwise = (DecisionRow) RuleFunctions.create(table, "rows", runtime("DecisionRow"));
			DecisionTables.setCellText(otherwise, output, "0");
			tx.commit();
		}
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		assertTrue(image.validate().toString(), image.validate().isValid());
		Simulation simulation = new Simulation(image.getJson(), NOW.getEpochSecond(), new ParameterStore());
		try {
			assertNull(simulation.start());
			assertTrue(simulation.isExternal("wetter.bewoelkung"));
			assertBlind(simulation, 42);
			assertNull(simulation.report("wetter.bewoelkung", Val.ofReal(10)));
			assertBlind(simulation, 50);
			assertNull(simulation.report("wetter.bewoelkung", Val.ofReal(80)));
			assertBlind(simulation, 0);
			assertNull(simulation.report("wetter.bewoelkung", Val.ofReal(29)));
			assertBlind(simulation, 50);
			assertEquals(CommandStatus.NOT_WRITABLE, simulation.command("wetter.bewoelkung", Val.ofReal(90)));
			assertBlind(simulation, 50);
		} finally {
			simulation.close();
		}

		// The simulation of the project: "Send from the installation" lets the source deliver the value.
		File workDir = Files.createTempDirectory("external-values").toFile();
		try (ProjectSimulation running = ProjectSimulation.start(_project, NOW.getEpochSecond(), workDir)) {
			assertBlind(running.simulation(), 42);
			running.send("wetter.bewoelkung", "12.5");
			assertBlind(running.simulation(), 50);
			running.send("wetter.bewoelkung", "70");
			assertBlind(running.simulation(), 0);
		} finally {
			FileUtilities.deleteR(workDir);
		}
	}

	private static void assertBlind(Simulation simulation, long position) {
		Val value = simulation.value("rollo");
		assertTrue("rollo has a value", value != null && value.has());
		assertEquals(position, Math.round(value.number()));
	}

	/**
	 * The image of the project is refused at the given path, the refusal shown at the given object.
	 */
	private ImageReport.Refusal assertRefused(String path, TLObject element) {
		RuntimeImage image = RuntimeImage.build(_project, 1, NOW);
		ImageReport report = image.validate();
		for (ImageReport.Refusal refusal : report.getRefusals()) {
			if (refusal.path().equals(path)) {
				assertSame(element, image.elementAt(path));
				assertNotNull(refusal.message());
				return refusal;
			}
		}
		fail("No refusal at " + path + ": " + report);
		return null;
	}

	/** The decoded member with its numbers as the JSON parser reads them. */
	private static Object normalized(Object json) throws Exception {
		return Json.parse(Json.write(json), 100);
	}

	private static ResKey problem(TLObject obj, String attribute) {
		return ExternalSources.problem(obj, attribute, obj.tValueByName(attribute));
	}

	private static Map<?, ?> datapoint(Map<?, ?> image, String id) {
		for (Object item : (List<?>) image.get("datapoints")) {
			if (id.equals(((Map<?, ?>) item).get("id"))) {
				return (Map<?, ?>) item;
			}
		}
		throw new AssertionError("No datapoint " + id);
	}

	private ApplicationDatapoint datapoint(String id, String type) {
		ApplicationDatapoint result =
			(ApplicationDatapoint) RuleFunctions.create(_project, "applicationDatapoints", runtime("ApplicationDatapoint"));
		result.setIdentifier(id);
		result.setType(classifier("DatapointValueType", type));
		return result;
	}

	private static ExternalBinding binding(ExternalSource source, ApplicationDatapoint datapoint) {
		ExternalBinding result = (ExternalBinding) RuleFunctions.create(source, "bindings", runtime("ExternalBinding"));
		result.setDatapoint(datapoint);
		return result;
	}

	private static com.top_logic.model.TLClassifier variable(String name) {
		return classifier("OpenMeteoVariable", name);
	}

	private static com.top_logic.model.TLClassifier classifier(String enumeration, String name) {
		return ((TLEnumeration) TLModelUtil.findType("ehome.runtime:" + enumeration)).getClassifier(name);
	}

	private static TLClass runtime(String name) {
		return (TLClass) TLModelUtil.findType("ehome.runtime:" + name);
	}

	private static TLObject create(String type) {
		return ModelService.getInstance().getFactory().createObject((TLClass) TLModelUtil.findType(type));
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestExternalValues.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE,
			StateDatapoints.Module.INSTANCE, PlanDays.Module.INSTANCE, DecisionCellCleanup.Module.INSTANCE));
	}

}
