/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.ai.logic;

import static test.de.haumacher.ehome.ai.logic.LogicFixture.read;
import static test.de.haumacher.ehome.ai.logic.LogicFixture.turn;
import static test.de.haumacher.ehome.ai.logic.TestLogicTools.definitions;

import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.model.TLObject;
import com.top_logic.ai.tool.api.ToolResult;

import de.haumacher.ehome.ai.logic.ExternalTools;
import de.haumacher.ehome.model.runtime.ExternalSource;
import de.haumacher.ehome.runtime.ExternalSources;

/**
 * The assistant's tools for external sources (haumacher/ehome #252) called as a chat run's turn calls
 * them, on the project of {@link LogicFixture}:
 *
 * <ul>
 * <li>the weather forecast feeding two datapoints is saved and listed without problems, and is the
 * image's member <code>external</code>;</li>
 * <li>a writable datapoint, an unknown variable and a URL the controller refuses are refused, and nothing
 * is saved;</li>
 * <li>saving under the same id replaces the source whole; <code>replaces</code> renames it;</li>
 * <li>a viewer reads and is refused saving; deleting answers the datapoints no longer fed.</li>
 * </ul>
 */
@SuppressWarnings("javadoc")
public class TestExternalTools extends BasicTestCase {

	private static final String WEATHER = """
		{"id": "weather", "preset": "open-meteo", "interval": 1800, "bindings": [
		{"datapoint": "outdoor.temp", "variable": "temperature"},
		{"datapoint": "outdoor.wind", "variable": "wind_speed", "unit": "km/h", "scale": 3.6}]}
		""";

	private final LogicFixture _fixture = new LogicFixture("ehomeExternalTools");

	private final ExternalTools _tools = new ExternalTools();

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_fixture.setUp();
	}

	@Override
	protected void tearDown() throws Exception {
		_fixture.tearDown();
		super.tearDown();
	}

	public void testSaveListAndImage() throws Exception {
		TLObject project = _fixture.project();
		ToolResult dry = turn(_fixture.installer(), c -> _tools.saveExternalSource(c, project, definitions(WEATHER), null, true));
		assertFalse(dry.text(), dry.failed());
		assertEquals(0, ExternalSources.of(project).size());

		ToolResult saved = turn(_fixture.installer(), c -> _tools.saveExternalSource(c, project, definitions(WEATHER), null, null));
		assertFalse(saved.text(), saved.failed());
		assertEquals(1, ExternalSources.of(project).size());
		ExternalSource source = (ExternalSource) ExternalSources.of(project).get(0);
		assertEquals("weather", source.getIdentifier());
		assertEquals(1800, ExternalSources.interval(source));
		assertEquals(2, ExternalSources.bindings(source).size());

		ToolResult listed = read(_fixture.installer(), () -> _tools.externalSources(project));
		assertFalse(listed.text(), listed.failed());
		assertTrue(listed.text(), listed.text().contains("\"variable\": \"wind_speed\""));
		assertFalse(listed.text(), listed.text().contains("\"problems\""));
		assertTrue(listed.text(), listed.text().contains("\"presetVariables\""));

		String image = String.valueOf(read(_fixture.installer(), () -> ExternalSources.json(project)));
		assertTrue(image, image.contains("preset=open-meteo"));
		assertTrue(image, image.contains("scale=3.6"));
	}

	public void testRefusals() throws Exception {
		TLObject project = _fixture.project();
		String writable = WEATHER.replace("outdoor.temp", "hall.light");
		ToolResult refused = turn(_fixture.installer(),
			c -> _tools.saveExternalSource(c, project, definitions(writable), null, null));
		assertTrue(refused.text(), refused.failed());
		assertTrue(refused.text(), refused.text().contains("binding 1 / datapoint"));

		String variable = WEATHER.replace("\"temperature\"", "\"snow\"");
		ToolResult unknown = turn(_fixture.installer(),
			c -> _tools.saveExternalSource(c, project, definitions(variable), null, null));
		assertTrue(unknown.text(), unknown.failed());
		assertTrue(unknown.text(), unknown.text().contains("snow"));

		String url = """
			{"id": "pv", "url": "ftp://example.org/{lat}", "bindings": [{"datapoint": "outdoor.lux", "path": "data.lux"}]}
			""";
		ToolResult badUrl = turn(_fixture.installer(), c -> _tools.saveExternalSource(c, project, definitions(url), null, null));
		assertTrue(badUrl.text(), badUrl.failed());
		assertTrue(badUrl.text(), badUrl.text().contains("source pv / url"));

		String path = """
			{"id": "pv", "url": "https://example.org/{lat}", "bindings": [{"datapoint": "outdoor.lux", "path": "data..lux"}]}
			""";
		ToolResult badPath = turn(_fixture.installer(), c -> _tools.saveExternalSource(c, project, definitions(path), null, null));
		assertTrue(badPath.text(), badPath.failed());
		assertTrue(badPath.text(), badPath.text().contains("binding 1 / path"));
		assertEquals(0, ExternalSources.of(project).size());

		ToolResult good = turn(_fixture.installer(), c -> _tools.saveExternalSource(c, project,
			definitions(url.replace("ftp:", "https:")), null, null));
		assertFalse(good.text(), good.failed());
		assertEquals(1, ExternalSources.of(project).size());
	}

	public void testReplaceRenameDelete() throws Exception {
		TLObject project = _fixture.project();
		assertFalse(turn(_fixture.installer(), c -> _tools.saveExternalSource(c, project, definitions(WEATHER), null, null)).failed());
		String one = """
			{"id": "weather", "preset": "open-meteo", "bindings": [{"datapoint": "outdoor.temp", "variable": "temperature_3h"}]}
			""";
		ToolResult replaced = turn(_fixture.installer(), c -> _tools.saveExternalSource(c, project, definitions(one), null, null));
		assertFalse(replaced.text(), replaced.failed());
		assertTrue(replaced.text(), replaced.text().startsWith("Replaced."));
		assertEquals(1, ExternalSources.of(project).size());
		TLObject source = ExternalSources.of(project).get(0);
		assertEquals(1, ExternalSources.bindings(source).size());
		assertEquals(ExternalSources.DEFAULT_INTERVAL, ExternalSources.interval(source));

		ToolResult renamed = turn(_fixture.installer(), c -> _tools.saveExternalSource(c, project,
			definitions(one.replace("\"weather\"", "\"forecast\"")), source, null));
		assertFalse(renamed.text(), renamed.failed());
		assertEquals(List.of(source), ExternalSources.of(project));
		assertEquals("forecast", ((ExternalSource) source).getIdentifier());

		ToolResult viewer = turn(_fixture.viewer(), c -> _tools.saveExternalSource(c, project, definitions(WEATHER), null, null));
		assertTrue(viewer.text(), viewer.failed());
		assertTrue(read(_fixture.viewer(), () -> _tools.externalSources(project)).text().contains("forecast"));

		ToolResult dry = turn(_fixture.installer(), c -> _tools.deleteExternalSources(c, List.of(source), true));
		assertTrue(dry.text(), dry.text().contains("outdoor.temp"));
		assertTrue(source.tValid());
		ToolResult deleted = turn(_fixture.installer(), c -> _tools.deleteExternalSources(c, List.of(source), null));
		assertFalse(deleted.text(), deleted.failed());
		assertEquals(0, ExternalSources.of(project).size());
		assertTrue(_fixture.datapoint("outdoor.temp").tValid());
	}

	public static Test suite() {
		return TestLogicTools.suite(TestExternalTools.class);
	}

}
