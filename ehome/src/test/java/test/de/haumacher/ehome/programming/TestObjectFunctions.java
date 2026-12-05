/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.programming;

import static test.de.haumacher.ehome.importer.TestEtsImport.importSample;
import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import junit.framework.Test;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;

import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.layout.provider.MetaResourceProvider;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContext;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.operational.Interface;
import de.haumacher.ehome.model.physical.Connector;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.programming.DeviceChanges;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DeviceTexts;
import de.haumacher.ehome.template.ObjectTypes;

/**
 * The function of a communication object in a device (haumacher/ehome #240), on the MDT AKK of the KNX test system
 * (<code>samples/KNX-Testsystem.knxproj</code>): every object of channel A has the text "Kanal A", only the function
 * tells them apart, and only a few placements of the program carry a function of their own. The function is the
 * object's where the placement has none, and the one entered at the device's connector wins over both. And the
 * tooltip of the device: its description, where it has one.
 */
@SuppressWarnings("javadoc")
public class TestObjectFunctions extends BasicTestCase {

	private static final String AKK = "M-0083_A-000C-21-83B5";

	public void testFunctions() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		importSample("samples/KNX-Testsystem.knxproj");
		List<TLObject> projects = SharedData.newProjects(before);
		try {
			assertEquals(1, projects.size());
			TLObject device = actuator(projects.get(0));
			Interface switching = placement(device, 0);
			Interface lock = placement(device, 4);
			Interface state = placement(device, 7);

			assertEquals("Schalten EIN/AUS", german(() -> DeviceTexts.function(device, switching)));
			assertEquals("Sperren", german(() -> DeviceTexts.function(device, lock)));
			assertEquals("Status", german(() -> DeviceTexts.function(device, state)));
			assertEquals("Lock", english(() -> DeviceTexts.function(device, lock)));
			assertEquals("Kanal A – Sperren", german(() -> DeviceTexts.objectLabel(device, lock)));

			// The function entered at the device wins.
			Connector connector = (Connector) ObjectTypes.connector(device, switching);
			assertNotNull(connector);
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				connector.setFunction("Flurlicht");
				tx.commit();
			}
			assertEquals("Flurlicht", german(() -> DeviceTexts.function(device, switching)));
			assertEquals("Kanal A – Flurlicht", german(() -> DeviceTexts.objectLabel(device, switching)));
			// The other objects keep the object's function.
			assertEquals("Sperren", german(() -> DeviceTexts.function(device, lock)));

			// The tooltip of the device: its description, line breaks kept, markup escaped.
			String plain = MetaResourceProvider.INSTANCE.getTooltip(device);
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				((Device) device).setDescription("Flur <EG>\nUnterverteilung");
				tx.commit();
			}
			assertEquals("Flur &lt;EG&gt;<br />Unterverteilung", MetaResourceProvider.INSTANCE.getTooltip(device));
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				((Device) device).setDescription(" ");
				tx.commit();
			}
			assertEquals(plain, MetaResourceProvider.INSTANCE.getTooltip(device));
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	private static TLObject actuator(TLObject project) {
		for (TLObject device : DeviceChanges.devices(project)) {
			for (Interface placed : new DeviceConfiguration(device).getActiveInterfaces().values()) {
				if (placed.getExtId().startsWith(AKK + "_")) {
					return device;
				}
			}
		}
		throw new AssertionError("No device of the program " + AKK);
	}

	private static Interface placement(TLObject device, int number) {
		String port = AKK + "_O-" + number;
		for (Interface placed : new DeviceConfiguration(device).getActiveInterfaces().values()) {
			if (port.equals(placed.getPort().getExtId())) {
				return placed;
			}
		}
		throw new AssertionError("No active communication object " + number);
	}

	private static String german(Supplier<String> text) {
		return inLocale(Locale.GERMAN, text);
	}

	private static String english(Supplier<String> text) {
		return inLocale(Locale.ENGLISH, text);
	}

	private static String inLocale(Locale locale, Supplier<String> text) {
		TLContext context = TLContext.getContext();
		Locale before = context.getCurrentLocale();
		context.setCurrentLocale(locale);
		try {
			return text.get();
		} finally {
			context.setCurrentLocale(before);
		}
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestObjectFunctions.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
