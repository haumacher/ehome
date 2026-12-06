/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.scan;

import static test.de.haumacher.ehome.importer.TestEtsImport.importSample;
import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import junit.extensions.TestSetup;
import junit.framework.Test;
import junit.framework.TestSuite;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;

import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.knx.ExtIds;
import de.haumacher.ehome.model.building.Building;
import de.haumacher.ehome.model.building.BuildingDefinition;
import de.haumacher.ehome.model.catalog.Manufacturer;
import de.haumacher.ehome.model.catalog.Product;
import de.haumacher.ehome.model.catalog.ProgramAssignment;
import de.haumacher.ehome.model.catalog.Variant;
import de.haumacher.ehome.model.operational.LoadProcedure;
import de.haumacher.ehome.model.operational.LoadStep;
import de.haumacher.ehome.model.operational.MaskVersion;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.physical.BusDevice;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.scan.BusScanner;
import de.haumacher.ehome.scan.CatalogMatch;
import de.haumacher.ehome.scan.DeviceStubs;
import de.haumacher.ehome.scan.FoundDevice;
import de.haumacher.ehome.scan.I18NConstants;
import de.haumacher.ehome.scan.InstallationBuilder;
import de.haumacher.ehome.scan.ScanRows;

/**
 * "Assign" at the stub of a device the catalog does not identify as exactly one product and program
 * offers a choice (haumacher/ehome #244, {@link DeviceStubs#choice(TLObject)}): the candidates of the
 * match where it offers several; for a device that reports no program and no order info (the case of
 * the issue, a GIRA device reporting its hardware type alone) the products and programs of its
 * manufacturer, without the programs for another mask version and those comparing another hardware
 * type. The chosen candidate replaces the stub, keeping its name, address, serial number and location.
 * A device the catalog identifies is assigned directly; one whose manufacturer the catalog does not
 * know is refused with the reason.
 *
 * <p>
 * The manufacturer GIRA (M-0008) and the mask versions come from the test system
 * (<code>samples/KNX-Testsystem.knxproj</code>); the products and programs offered are created in the
 * catalog by the test and deleted again.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestStubChoice extends BasicTestCase {

	private static final int GIRA = 0x08;

	private static final int MASK = 0x0705;

	private static final int ADDRESS = 0x1107;

	private static final byte[] SERIAL = HexFormat.of().parseHex("000a0476250b");

	private static final byte[] HARDWARE_TYPE = HexFormat.of().parseHex("000a00000034");

	private static final byte[] OTHER_HARDWARE_TYPE = HexFormat.of().parseHex("000a00000099");

	/** A product of GIRA whose program declares no compared hardware type (the program of the issue). */
	private static final int PLAIN = 0x7A01;

	/** A program for another mask version. */
	private static final int OTHER_MASK = 0x7A02;

	/** A program comparing another hardware type. */
	private static final int OTHER_HARDWARE = 0x7A03;

	/** A program comparing the hardware type of the device. */
	private static final int SAME_HARDWARE = 0x7A04;

	/** A program carried by two products. */
	private static final int TWO_PRODUCTS = 0x7A05;

	/** A program the catalog has in version 2, the device reports version 1 (the case of the issue). */
	private static final int OTHER_VERSION = 0x7A06;

	/** The order info of a device that reports none (the stub of the issue). */
	private static final String NO_ORDER_INFO = "FF FF FF FF FF FF FF FF FF FF";

	static List<TLObject> _before;

	/** The catalog created by the test, to be deleted. */
	static List<TLObject> _created;

	static Program _plain;

	static Program _otherMask;

	static Program _otherHardware;

	static Program _sameHardware;

	static Program _twoProducts;

	static Program _otherVersion;

	/**
	 * The case of the issue: a stub reporting application N version 1 (and no order info, as
	 * <code>FF…</code>), whose manufacturer's catalog has application N in version 2 only (comparing no
	 * hardware type), is offered that program first, before the other products of the manufacturer;
	 * choosing it replaces the stub by a device with that program, keeping name, address, serial number
	 * and location. The device does not run that program yet: it is not recorded as loaded, the next
	 * full download brings it.
	 */
	public void testOtherVersionFirst() throws Exception {
		TLObject project = TestScanTakeOver.emptyProject("Stub other version");
		try {
			FoundDevice found = new FoundDevice(ADDRESS, FoundDevice.Source.BUS, MASK, GIRA, SERIAL,
				new byte[] { 0x00, GIRA, 0x7A, 0x06, 0x01 }, HARDWARE_TYPE, NO_ORDER_INFO, List.of(), List.of());
			assertNull("FF… is no order info.", found.orderNumber());
			TLObject stub = stub(project, found);
			assertNull(DeviceStubs.found(stub).orderNumber());
			assertEquals(CatalogMatch.Kind.UNIDENTIFIED, CatalogMatch.match(DeviceStubs.found(stub)).kind());

			List<CatalogMatch.Candidate> choice = DeviceStubs.choice(stub);
			assertTrue(choice.size() > 1);
			assertSame("The same application first.", _otherVersion, choice.get(0).program());
			assertTrue("The other products of the manufacturer follow.", programs(choice).contains(_plain));
			assertFalse(programs(choice).contains(_otherMask));
			assertFalse(programs(choice).contains(_otherHardware));

			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				((BusDevice) stub).setTitle("Jalousie Flur");
				tx.commit();
			}
			TLObject device;
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				device = DeviceStubs.assign(stub, choice.get(0));
				tx.commit();
			}
			assertFalse(stub.tValid());
			assertSame(device, InstallationBuilder.device(project, ADDRESS));
			assertSame(_otherVersion, DeviceConfiguration.program(device));
			assertEquals("Jalousie Flur", ((BusDevice) device).getTitle());
			assertEquals(found.serialStored(), ((BusDevice) device).getSerialNumber());
			assertEquals("The address is loaded, the program not.", Set.of(part("IndividualAddress")),
				((Device) device).getLoaded());
		} finally {
			TestScanTakeOver.delete(project);
		}
	}

	/**
	 * A stub reporting manufacturer, mask version and hardware type, but no
	 * program and no order info, is offered the products of its manufacturer, among them the one whose
	 * program compares no hardware type; choosing it replaces the stub, keeping name, address, serial
	 * number and location. Programs for another mask version and programs comparing another hardware
	 * type are not offered.
	 */
	public void testManufacturerChoice() throws Exception {
		TLObject project = TestScanTakeOver.emptyProject("Stub choice");
		try {
			TLObject stub = stub(project, new FoundDevice(ADDRESS, FoundDevice.Source.BUS, MASK, GIRA, SERIAL, null,
				HARDWARE_TYPE, null, List.of(), List.of()));
			assertEquals(CatalogMatch.Kind.UNIDENTIFIED, CatalogMatch.match(DeviceStubs.found(stub)).kind());

			List<CatalogMatch.Candidate> choice = DeviceStubs.choice(stub);
			Set<Program> programs = programs(choice);
			assertTrue(programs.toString(), programs.contains(_plain));
			assertTrue(programs.toString(), programs.contains(_sameHardware));
			assertFalse("Another mask version.", programs.contains(_otherMask));
			assertFalse("Another hardware type.", programs.contains(_otherHardware));
			assertTrue("Only programs of the manufacturer.",
				programs.stream().allMatch(p -> ((Manufacturer) CatalogMatch.manufacturer(GIRA)).getPrograms().contains(p)));
			List<Map<String, Object>> rows = ScanRows.candidateRows(choice);
			assertEquals(choice.size(), rows.size());

			TLObject building;
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				building = create("ehome.building:Building");
				((Building) building).setName("Haus");
				((Project) project).setBuildings(List.of((BuildingDefinition) building));
				((BusDevice) stub).setTitle("Taster Flur");
				((BusDevice) stub).setLocation((BuildingDefinition) building);
				tx.commit();
			}
			String extId = ExtIds.extId(stub);
			TLObject line = stub.tContainer();
			CatalogMatch.Candidate chosen = choice.stream().filter(c -> c.program() == _plain).findFirst().orElseThrow();
			TLObject device;
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				device = DeviceStubs.assign(stub, chosen);
				tx.commit();
			}
			assertFalse("Replaced.", stub.tValid());
			assertTrue(DeviceStubs.isDevice(device));
			assertSame(device, InstallationBuilder.device(project, ADDRESS));
			assertSame(line, device.tContainer());
			assertSame(_plain, DeviceConfiguration.program(device));
			assertSame(chosen.variant(), ((Device) device).getType());
			assertSame(chosen.assignment(), ((Device) device).getProgram());
			assertEquals(Integer.valueOf(7), ((BusDevice) device).getAddress());
			assertEquals("Taster Flur", ((BusDevice) device).getTitle());
			assertEquals(new FoundDevice(ADDRESS, FoundDevice.Source.BUS, null, null, SERIAL, null, null, null,
				List.of(), List.of()).serialStored(), ((BusDevice) device).getSerialNumber());
			assertSame(building, ((BusDevice) device).getLocation());
			assertEquals(extId, ExtIds.extId(device));
		} finally {
			TestScanTakeOver.delete(project);
		}
	}

	/**
	 * A stub reporting a program the catalog does not have is offered the products of its
	 * manufacturer as well; where its order info names a variant, only the candidates of that variant.
	 * A candidate outside the choice is refused.
	 */
	public void testOrderNumberNarrows() throws Exception {
		TLObject project = TestScanTakeOver.emptyProject("Stub choice by order");
		try {
			byte[] unknownProgram = { 0x00, GIRA, 0x7A, (byte) 0xFF, 0x01 };
			TLObject stub = stub(project, new FoundDevice(ADDRESS, FoundDevice.Source.BUS, MASK, GIRA, SERIAL,
				unknownProgram, HARDWARE_TYPE, order(SAME_HARDWARE) + "000", List.of(), List.of()));
			assertEquals(CatalogMatch.Kind.UNIDENTIFIED, CatalogMatch.match(DeviceStubs.found(stub)).kind());
			List<CatalogMatch.Candidate> choice = DeviceStubs.choice(stub);
			assertEquals(Set.of(_sameHardware), programs(choice));

			CatalogMatch.Candidate other = CatalogMatch.byManufacturer(new FoundDevice(ADDRESS, FoundDevice.Source.BUS,
				MASK, GIRA, null, null, null, null, List.of(), List.of())).stream()
				.filter(c -> c.program() == _plain).findFirst().orElseThrow();
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				DeviceStubs.assign(stub, other);
				fail("No candidate of the choice.");
			} catch (TopLogicException ex) {
				assertEquals(I18NConstants.ERROR_NO_CANDIDATE, ex.getErrorKey());
			}
			assertTrue(stub.tValid());
		} finally {
			TestScanTakeOver.delete(project);
		}
	}

	/**
	 * Where the catalog offers several candidates for the program the stub reports, the choice is the
	 * match's; "Assign" without a choice asks for one.
	 */
	public void testMatchChoice() throws Exception {
		TLObject project = TestScanTakeOver.emptyProject("Stub match choice");
		try {
			TLObject stub = stub(project, reporting(TWO_PRODUCTS));
			CatalogMatch.Match match = CatalogMatch.match(DeviceStubs.found(stub));
			assertEquals(CatalogMatch.Kind.CHOICE, match.kind());
			assertEquals(2, match.candidates().size());
			assertEquals(match.candidates(), DeviceStubs.choice(stub));
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				DeviceStubs.assign(stub);
				fail("A choice.");
			} catch (TopLogicException ex) {
				assertEquals(I18NConstants.ERROR_NO_CANDIDATE, ex.getErrorKey());
			}

			TLObject device;
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				device = DeviceStubs.assign(stub, match.candidates().get(1));
				tx.commit();
			}
			assertSame(match.candidates().get(1).variant(), ((Device) device).getType());
		} finally {
			TestScanTakeOver.delete(project);
		}
	}

	/**
	 * A stub the catalog identifies as exactly one product and program offers no choice: "Assign"
	 * replaces it directly, as before.
	 */
	public void testUniqueAssignedDirectly() throws Exception {
		TLObject project = TestScanTakeOver.emptyProject("Stub unique");
		try {
			TLObject stub = stub(project, reporting(PLAIN));
			assertEquals(CatalogMatch.Kind.UNIQUE, CatalogMatch.match(DeviceStubs.found(stub)).kind());
			assertEquals(List.of(), DeviceStubs.choice(stub));
			TLObject device;
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				device = DeviceStubs.assign(stub);
				tx.commit();
			}
			assertFalse(stub.tValid());
			assertSame(_plain, DeviceConfiguration.program(device));
			assertEquals("Address and program are loaded.",
				Set.of(part("IndividualAddress"), part("ApplicationProgram")), ((Device) device).getLoaded());
		} finally {
			TestScanTakeOver.delete(project);
		}
	}

	/**
	 * A stub whose manufacturer the catalog does not know, or that reports none, offers no choice:
	 * "Assign" refuses with the reason.
	 */
	public void testUnknownManufacturerRefused() throws Exception {
		TLObject project = TestScanTakeOver.emptyProject("Stub unknown manufacturer");
		try {
			int unknown = 0x7FEE;
			assertNull(CatalogMatch.manufacturer(unknown));
			TLObject stub = stub(project, new FoundDevice(ADDRESS, FoundDevice.Source.BUS, MASK, unknown, SERIAL, null,
				HARDWARE_TYPE, null, List.of(), List.of()));
			assertEquals(List.of(), DeviceStubs.choice(stub));
			assertRefused(stub, I18NConstants.ERROR_NO_PRODUCT_DATA_HARDWARE__MANUFACTURER_TYPE.fill("M-7FEE",
				"00 0A 00 00 00 34"));

			TLObject ordered = stub(project, new FoundDevice(ADDRESS + 2, FoundDevice.Source.BUS, MASK, unknown, SERIAL,
				null, HARDWARE_TYPE, "5133 00", List.of(), List.of()));
			assertRefused(ordered, I18NConstants.ERROR_NO_PRODUCT_DATA__MANUFACTURER_ORDER.fill("M-7FEE", "5133 00"));
			assertEquals("No product data for M-7FEE, order number 5133 00 – import the manufacturer's product data.",
				Resources.getInstance(Locale.ENGLISH).getString(
					I18NConstants.ERROR_NO_PRODUCT_DATA__MANUFACTURER_ORDER.fill("M-7FEE", "5133 00")));

			TLObject anonymous = stub(project, new FoundDevice(ADDRESS + 1, FoundDevice.Source.BUS, MASK, null, SERIAL,
				null, null, null, List.of(), List.of()));
			assertEquals(List.of(), DeviceStubs.choice(anonymous));
			assertRefused(anonymous, I18NConstants.ERROR_NO_PRODUCT_DATA__MANUFACTURER.fill("?"));
		} finally {
			TestScanTakeOver.delete(project);
		}
	}

	private static void assertRefused(TLObject stub, ResKey reason) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DeviceStubs.assign(stub);
			fail("Refused.");
		} catch (TopLogicException ex) {
			assertEquals(reason, ex.getErrorKey());
		}
		assertTrue(stub.tValid());
	}

	private static TLClassifier part(String name) {
		return (TLClassifier) TLModelUtil.findPart("ehome.physical:DownloadPart#" + name);
	}

	private static Set<Program> programs(List<CatalogMatch.Candidate> candidates) {
		Set<Program> result = new LinkedHashSet<>();
		for (CatalogMatch.Candidate candidate : candidates) {
			result.add(candidate.program());
		}
		return result;
	}

	/** A GIRA device reporting the given application number, version 1. */
	private static FoundDevice reporting(int application) {
		byte[] program = { 0x00, GIRA, (byte) (application >>> 8), (byte) application, 0x01 };
		return new FoundDevice(ADDRESS, FoundDevice.Source.BUS, MASK, GIRA, SERIAL, program, HARDWARE_TYPE, null,
			List.of(), List.of());
	}

	private static TLObject stub(TLObject project, FoundDevice found) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			TLObject stub = DeviceStubs.record(project, found);
			tx.commit();
			return stub;
		}
	}

	private static String order(int application) {
		return String.format("T%04X", application);
	}

	/**
	 * Creates the products and programs of GIRA the tests choose from.
	 */
	static void createCatalog() {
		Manufacturer manufacturer = (Manufacturer) CatalogMatch.manufacturer(GIRA);
		assertNotNull("The test system brings GIRA.", manufacturer);
		for (Program program : manufacturer.getPrograms()) {
			assertFalse("A test program number is free.", Set.of(PLAIN, OTHER_MASK, OTHER_HARDWARE, SAME_HARDWARE,
				TWO_PRODUCTS, OTHER_VERSION).contains(program.getApplicationNumber()));
		}
		MaskVersion mask = mask(m -> m == MASK);
		MaskVersion otherMask = mask(m -> m != MASK);
		_created = new ArrayList<>();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			_plain = program(manufacturer, PLAIN, mask, null);
			_otherMask = program(manufacturer, OTHER_MASK, otherMask, null);
			_otherHardware = program(manufacturer, OTHER_HARDWARE, mask, OTHER_HARDWARE_TYPE);
			_sameHardware = program(manufacturer, SAME_HARDWARE, mask, HARDWARE_TYPE);
			_twoProducts = program(manufacturer, TWO_PRODUCTS, mask, null);
			_otherVersion = program(manufacturer, OTHER_VERSION, mask, null);
			_otherVersion.setApplicationVersion(Integer.valueOf(2));
			_otherVersion.setExtId(String.format("M-0008_A-%04X-02-T244", OTHER_VERSION));
			product(manufacturer, _plain, order(PLAIN));
			product(manufacturer, _otherMask, order(OTHER_MASK));
			product(manufacturer, _otherHardware, order(OTHER_HARDWARE));
			product(manufacturer, _sameHardware, order(SAME_HARDWARE));
			product(manufacturer, _twoProducts, order(TWO_PRODUCTS) + "A");
			product(manufacturer, _twoProducts, order(TWO_PRODUCTS) + "B");
			product(manufacturer, _otherVersion, order(OTHER_VERSION));
			tx.commit();
		}
		assertEquals("000A00000099", CatalogMatch.hardwareTypeText(_otherHardware));
	}

	private static MaskVersion mask(java.util.function.IntPredicate number) {
		for (TLObject obj : instances("ehome.operational:MaskVersion")) {
			if (number.test(((MaskVersion) obj).getNumber())) {
				return (MaskVersion) obj;
			}
		}
		throw new AssertionError("No mask version.");
	}

	private static Program program(Manufacturer manufacturer, int application, MaskVersion mask, byte[] hardwareType) {
		Program program = (Program) create("ehome.operational:Program");
		program.setExtId(String.format("M-0008_A-%04X-01-T244", application));
		program.setApplicationNumber(Integer.valueOf(application));
		program.setApplicationVersion(Integer.valueOf(1));
		program.setMask(mask);
		if (hardwareType != null) {
			LoadStep step = (LoadStep) create("ehome.operational:LoadStep");
			step.setKind((TLClassifier) TLModelUtil.findPart("ehome.operational:LoadStepKind#CompareProp"));
			step.setObjectIndex(Integer.valueOf(0));
			step.setPropertyId(Integer.valueOf(BusScanner.PID_HARDWARE_TYPE));
			step.setInlineData(BinaryDataFactory.createBinaryData(hardwareType));
			LoadProcedure procedure = (LoadProcedure) create("ehome.operational:LoadProcedure");
			procedure.addStep(step);
			program.addLoadProcedure(procedure);
		}
		Set<Program> programs = new LinkedHashSet<>(manufacturer.getPrograms());
		programs.add(program);
		manufacturer.setPrograms(programs);
		_created.add(program);
		return program;
	}

	private static void product(Manufacturer manufacturer, Program program, String orderNumber) {
		Product product = (Product) create("ehome.catalog:Product");
		product.setName("Test product " + orderNumber);
		Variant variant = (Variant) create("ehome.catalog:Variant");
		variant.setOrderNumber(orderNumber);
		ProgramAssignment assignment = (ProgramAssignment) create("ehome.catalog:ProgramAssignment");
		assignment.setProgram(program);
		product.setVariants(Set.of(variant));
		product.setPrograms(Set.of(assignment));
		Set<Product> products = new LinkedHashSet<>(manufacturer.getProducts());
		products.add(product);
		manufacturer.setProducts(products);
		_created.add(0, product);
	}

	private static TLObject create(String type) {
		return ModelService.getInstance().getFactory().createObject((TLClass) TLModelUtil.findType(type));
	}

	/**
	 * Imports the test system (for GIRA and the mask versions) and creates the catalog of the tests,
	 * and deletes both again.
	 */
	private static Test withCatalog(Test test) {
		return new TestSetup(test) {
			@Override
			protected void setUp() throws Exception {
				ThreadContext.inSystemContext(TestStubChoice.class, () -> {
					_before = instances("ehome.project:Project");
					importSample("samples/KNX-Testsystem.knxproj");
					createCatalog();
					return null;
				});
			}

			@Override
			protected void tearDown() throws Exception {
				ThreadContext.inSystemContext(TestStubChoice.class, () -> {
					try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
						for (TLObject obj : _created) {
							if (obj.tValid()) {
								obj.tDelete();
							}
						}
						tx.commit();
					}
					SharedData.deleteProjects(SharedData.newProjects(_before));
					return null;
				});
				_created = null;
				_before = null;
			}
		};
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(withCatalog(new TestSuite(TestStubChoice.class)),
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
