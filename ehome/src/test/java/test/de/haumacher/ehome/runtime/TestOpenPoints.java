/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.runtime;

import static test.de.haumacher.ehome.importer.TestEtsImport.asRoot;
import static test.de.haumacher.ehome.importer.TestEtsImport.importSample;
import static test.de.haumacher.ehome.importer.TestEtsImport.instances;
import static test.de.haumacher.ehome.runtime.TestFunctionProposal.address;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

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
import com.top_logic.util.TLContext;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.logical.GroupAddress;
import de.haumacher.ehome.model.logical.ProjectDatapoint;
import de.haumacher.ehome.model.operational.Interface;
import de.haumacher.ehome.model.physical.Connection;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.Function;
import de.haumacher.ehome.model.runtime.Reaction;
import de.haumacher.ehome.model.runtime.Rule;
import de.haumacher.ehome.model.runtime.WriteAction;
import de.haumacher.ehome.programming.DeviceSettings;
import de.haumacher.ehome.programming.GroupAddressConnections;
import de.haumacher.ehome.programming.ObjectFlags;
import de.haumacher.ehome.programming.download.DownloadQueue;
import de.haumacher.ehome.runtime.ApplicationDatapoints;
import de.haumacher.ehome.runtime.DatapointNames;
import de.haumacher.ehome.runtime.DatapointSettings;
import de.haumacher.ehome.runtime.Deployer;
import de.haumacher.ehome.runtime.FunctionProposal;
import de.haumacher.ehome.runtime.GroupAddressIds;
import de.haumacher.ehome.runtime.OpenPoints;
import de.haumacher.ehome.runtime.RuleFunctions;
import de.haumacher.ehome.runtime.RuleReads;
import de.haumacher.ehome.runtime.RuntimeFunctions;
import de.haumacher.ehome.runtime.RuntimeImage;

/**
 * The open points of a project and their fixes (haumacher/ehome #247), on the KNX test system.
 *
 * <p>
 * A rule reading status addresses of two devices whose only senders lack the read flag has one point
 * per address, each with one fix setting the flag of its sender. The fix kind chosen for all selected
 * points sets the flag of each sender: the points are gone, both devices have the change for their
 * next download. A point not selected is left alone. Where several objects send on an address, the
 * point has one fix per sender: the kind applied to it changes nothing and says so, the fix the user
 * picks sets that sender's flag alone. A warning at a field of a rule and a refusal of the image are
 * points about their objects; the points of another project never appear.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestOpenPoints extends BasicTestCase {

	/**
	 * Status addresses of two devices, each with its only sender without the read flag: one fix kind
	 * applied to all selected points sets the flag of each sender.
	 */
	public void testFixSelectedPoints() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		importSample("samples/KNX-Testsystem.knxproj");
		List<TLObject> projects = SharedData.newProjects(before);
		TLObject other = null;
		try {
			TLObject project = projects.get(0);

			// Three addresses each of two devices, the only sender of each without the read flag.
			Map<TLObject, List<TLObject>> byDevice = new LinkedHashMap<>();
			for (TLObject address : RuntimeFunctions.groupAddresses(project)) {
				List<TLObject> senders = senders(address);
				if (senders.size() == 1 && GroupAddressConnections.connections(address).size() == 1) {
					byDevice.computeIfAbsent(GroupAddressConnections.device(senders.get(0)), d -> new ArrayList<>())
						.add(senders.get(0));
				}
			}
			List<TLObject> chosen = new ArrayList<>();
			List<TLObject> devices = new ArrayList<>();
			for (Map.Entry<TLObject, List<TLObject>> entry : byDevice.entrySet()) {
				if (entry.getValue().size() >= 3 && devices.size() < 2) {
					devices.add(entry.getKey());
					chosen.addAll(entry.getValue().subList(0, 3));
				}
			}
			assertEquals(byDevice.toString(), 2, devices.size());
			// The third sender of the second device is read by the rule but not selected.
			TLObject unselected = chosen.remove(chosen.size() - 1);
			update(() -> {
				for (TLObject connection : chosen) {
					clearReadFlag(connection);
				}
				clearReadFlag(unselected);
			});

			Rule rule = rule(project, "status", "Status", withUnselected(chosen, unselected));
			List<OpenPoints.Point> reads = reads(OpenPoints.pointsOf(rule));
			assertEquals(en(() -> reads.stream().map(p -> text(p.message())).toList().toString()), 6, reads.size());
			List<OpenPoints.Point> selected = new ArrayList<>();
			for (OpenPoints.Point point : reads) {
				assertSame(rule, point.object());
				// The read flag of the sender, and the controller keeping the value (haumacher/ehome #248).
				assertEquals(List.of(RuleReads.READ_FLAG.id(), RuleReads.CONTROLLER_KEEPS.id()),
					point.fixes().stream().map(f -> f.kind().id()).toList());
				if (!point.connections().contains(unselected)) {
					selected.add(point);
				}
			}
			assertEquals(5, selected.size());
			// Each point names its sender in its fix.
			for (OpenPoints.Point point : selected) {
				TLObject sender = point.connections().get(0);
				assertEquals(en(() -> "Set the read flag of \"" + GroupAddressConnections.objectText(sender) + "\" ("
					+ GroupAddressConnections.addressText(GroupAddressConnections.device(sender)) + ")"),
					en(() -> text(point.fixes().get(0).label())));
			}
			// The points of one device stand together.
			List<TLObject> order = reads.stream().map(p -> GroupAddressConnections.device(p.connections().get(0))).toList();
			for (TLObject device : devices) {
				assertEquals(order.toString(), order.lastIndexOf(device) - order.indexOf(device) + 1,
					order.stream().filter(d -> d == device).count());
			}

			// The kinds for the selected points, each offered by all five.
			List<Map<String, Object>> choices = OpenPoints.choices(selected);
			assertEquals(2, choices.size());
			assertEquals(Integer.valueOf(5), choices.get(0).get("points"));
			assertEquals(RuleReads.READ_FLAG, choices.get(0).get("choice"));
			assertEquals(Integer.valueOf(5), choices.get(1).get("points"));
			assertEquals(RuleReads.CONTROLLER_KEEPS, choices.get(1).get("choice"));

			// The devices as if their configuration had been downloaded long ago.
			Date longAgo = new Date(0);
			update(() -> devices.forEach(device -> ((Device) device).setConfigurationChanged(longAgo)));
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				assertNull(OpenPoints.apply(selected, choices.get(0)));
				tx.commit();
			}
			for (TLObject sender : chosen) {
				TLObject address = target(sender);
				assertEquals(List.of(sender), RuleReads.readers(address));
				assertTrue(DatapointSettings.derive(address).readOnStart());
			}
			// The point not selected is left alone.
			List<OpenPoints.Point> left = reads(OpenPoints.pointsOf(rule));
			assertEquals(1, left.size());
			assertEquals(List.of(unselected), left.get(0).connections());
			assertEquals(List.of(), RuleReads.readers(target(unselected)));
			// Both devices have the change for their next download.
			List<TLObject> pending = asRoot(() -> DownloadQueue.pendingDevices(project));
			for (TLObject device : devices) {
				assertTrue(pending.contains(device));
				assertTrue(((Device) device).getConfigurationChanged().after(longAgo));
			}

			// The points of another project never appear.
			other = otherProject();
			TLObject otherProject = other;
			List<OpenPoints.Point> otherPoints = OpenPoints.points(other);
			assertFalse(otherPoints.isEmpty());
			for (OpenPoints.Point point : otherPoints) {
				assertSame(other, RuntimeFunctions.project(point.object()));
			}
			for (OpenPoints.Point point : OpenPoints.points(project)) {
				assertSame(project, RuntimeFunctions.project(point.object()));
				assertNotSame(otherProject, RuntimeFunctions.project(point.object()));
			}
		} finally {
			if (other != null) {
				projects.add(other);
			}
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * Several senders on an address a rule reads: one fix per sender, the kind applied changes
	 * nothing and says so, the fix picked sets the flag of its sender alone. A warning at a field of a
	 * rule and a refusal of the image are points about their objects.
	 */
	public void testSeveralSendersWarningsRefusals() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		importSample("samples/KNX-Testsystem.knxproj");
		List<TLObject> projects = SharedData.newProjects(before);
		try {
			TLObject project = projects.get(0);
			TLObject key1 = address(project, "0/0/1");
			TLObject key2 = address(project, "0/0/2");
			TLObject first = senders(key1).get(0);
			TLObject second = senders(key2).get(0);
			// Key 2 sends on the address of key 1 instead of its own.
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				TLObject device = GroupAddressConnections.device(second);
				Interface placed = GroupAddressConnections.object(second);
				DeviceSettings.disconnect(second);
				second = DeviceSettings.connect(device, placed, key1,
					((TLEnumeration) TLModelUtil.findType("ehome.physical:ConnectionType")).getClassifier("send"));
				tx.commit();
			}
			TLObject one = first;
			TLObject two = second;
			assertEquals(List.of(), RuleReads.readers(key1));

			Rule rule = rule(project, "flur", "Hall", List.of(first));
			List<OpenPoints.Point> reads = reads(OpenPoints.pointsOf(rule));
			assertEquals(1, reads.size());
			OpenPoints.Point point = reads.get(0);
			assertEquals(List.of(one, two), point.connections());
			assertEquals(3, point.fixes().size());
			assertEquals(2, point.fixes(RuleReads.READ_FLAG).size());
			assertEquals(1, point.fixes(RuleReads.CONTROLLER_KEEPS).size());

			// The kind applied to the point: several fixes to choose from, nothing set, the point named.
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				ResKey left = OpenPoints.apply(List.of(point), RuleReads.READ_FLAG);
				assertNotNull(left);
				assertTrue(en(() -> text(left)), en(() -> text(left)).contains("Taste1 (0/0/1)"));
				tx.commit();
			}
			assertEquals(List.of(), RuleReads.readers(key1));

			// For the single point, its fixes are the choice; the second one sets the flag of key 2 alone.
			List<Map<String, Object>> choices = OpenPoints.choices(List.of(point));
			assertEquals(3, choices.size());
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				assertNull(OpenPoints.apply(List.of(point), choices.get(1)));
				tx.commit();
			}
			assertEquals(List.of(two), RuleReads.readers(key1));
			assertEquals(List.of(), reads(OpenPoints.pointsOf(rule)));

			// A warning at a field: a value of 0 written to a truth value.
			ProjectDatapoint light = (ProjectDatapoint) address(project, "0/0/34");
			WriteAction write;
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				Reaction reaction = reaction(rule);
				write = (WriteAction) RuleFunctions.create(reaction, "actions", runtime("WriteAction"));
				write.setDatapoint(light);
				write.setValue("0");
				tx.commit();
			}
			OpenPoints.Point warning = only(OpenPoints.points(project), OpenPoints.Kind.WARNING, write);
			assertEquals("value", warning.field().getName());
			assertTrue(OpenPoints.pointsOf(rule).contains(warning));

			// A refusal of the image: the level command of a dimmer is a truth value.
			Function dimmer;
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				dimmer = (Function) create("ehome.runtime:Function");
				dimmer.setNameKey(ResKey.builder().add(Locale.GERMAN, "Dimmer").build());
				dimmer.setIdentifier("open-points-dimmer");
				dimmer.setKind(FunctionProposal.classifier("dimmer"));
				dimmer.setLevelCommand(light);
				dimmer.setLevel(light);
				List<Function> functions = new ArrayList<>(((Project) project).getFunctions());
				functions.add(dimmer);
				((Project) project).setFunctions(functions);
				tx.commit();
			}
			only(OpenPoints.points(project), OpenPoints.Kind.REFUSAL, dimmer);
			assertTrue(OpenPoints.pointsOf(dimmer).stream().allMatch(p -> p.object() == dimmer));
			assertFalse(OpenPoints.pointsOf(rule).stream().anyMatch(p -> p.object() == dimmer));
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * The controller keeps the value (haumacher/ehome #248): offered beside the read flag on a sender
	 * without it, alone where no object sends; applied by kind to two selected points it sets
	 * persistence, the read answer and the neutral value of the type, the points are gone and the
	 * read-flag fix was not applied. The image carries the initial value (schema 1.11), validates and
	 * compiles to format 1.4, which a controller of 1.3 refuses before sending. Without persistence
	 * the image leaves it out and a warning at the field names it; the controller answering reads,
	 * no read flag is offered or set (one answerer).
	 */
	public void testControllerKeepsTheValue() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		importSample("samples/KNX-Testsystem.knxproj");
		List<TLObject> projects = SharedData.newProjects(before);
		try {
			TLObject project = projects.get(0);
			List<TLObject> single = singleSenders(project);
			assertTrue(single.toString(), single.size() >= 2);
			TLObject flagless = single.get(0);
			TLObject removed = single.get(1);
			TLObject owned = target(flagless);
			TLObject orphan = target(removed);
			update(() -> {
				clearReadFlag(flagless);
				// The type stays the address's own when its only object is gone.
				((GroupAddress) orphan).setDatapointTypes(List.of(((GroupAddress) orphan).getEffectiveDatapointType()));
				DeviceSettings.disconnect(removed);
			});

			Rule rule = rule(project, "keep", "Keep", List.of(flagless));
			update(() -> reaction(rule).setCondition("@\"" + GroupAddressIds.datapointId(orphan) + "\""));
			List<OpenPoints.Point> reads = reads(OpenPoints.pointsOf(rule));
			assertEquals(2, reads.size());
			OpenPoints.Point noReadFlag = point(reads, owned);
			OpenPoints.Point noObject = point(reads, orphan);
			// The read flag and the controller keeping the value: the user picks.
			assertEquals(2, noReadFlag.fixes().size());
			assertEquals(1, noReadFlag.fixes(RuleReads.READ_FLAG).size());
			assertEquals(1, noReadFlag.fixes(RuleReads.CONTROLLER_KEEPS).size());
			assertEquals(List.of(RuleReads.CONTROLLER_KEEPS.id()), noObject.fixes().stream().map(f -> f.kind().id()).toList());
			assertEquals(en(() -> "The controller keeps the value of \"" + DatapointNames.name(orphan) + "\""),
				en(() -> text(noObject.fixes().get(0).label())));

			List<Map<String, Object>> choices = OpenPoints.choices(List.of(noReadFlag, noObject));
			assertEquals(2, choices.size());
			Map<String, Object> keep = choices.stream()
				.filter(c -> c.get("choice") == RuleReads.CONTROLLER_KEEPS).findFirst().orElseThrow();
			assertEquals(Integer.valueOf(2), keep.get("points"));
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				assertNull(OpenPoints.apply(List.of(noReadFlag, noObject), keep));
				tx.commit();
			}
			assertEquals(List.of(), reads(OpenPoints.pointsOf(rule)));
			for (TLObject address : List.of(owned, orphan)) {
				GroupAddress settings = (GroupAddress) address;
				assertTrue(settings.getRuntimePersist());
				assertTrue(settings.getRuntimeReadable());
				assertEquals(ApplicationDatapoints.neutralInitial(DatapointSettings.valueType(address)),
					settings.getRuntimeInitial());
			}
			// The read flag was not set.
			assertEquals(List.of(), RuleReads.readers(owned));

			// The image: the initial value of the persisted, readable datapoint, schema 1.11, format 1.4.
			update(() -> ((GroupAddress) owned).setRuntimeInitial("true"));
			RuntimeImage image = RuntimeImage.build(project, 1, Instant.EPOCH);
			Map<?, ?> datapoint = datapoint(image, owned);
			assertEquals(Boolean.TRUE, datapoint.get("persist"));
			assertEquals(Boolean.TRUE, datapoint.get("readable"));
			assertEquals(Boolean.TRUE, datapoint.get("initial"));
			assertNotNull(((Map<?, ?>) datapoint.get("knx")).get("send"));
			assertEquals("1.11", ((Map<?, ?>) image.getJson().get("image")).get("schemaVersion"));
			assertTrue(image.validate().toString(), image.validate().isValid());
			byte[] bytes = image.compile(null);
			assertEquals(4, (bytes[6] & 0xFF) | (bytes[7] & 0xFF) << 8);
			ResKey refusal = Deployer.formatRefusal("1.3", "C", image.getJson());
			assertNotNull(refusal);
			assertEquals("The controller C reads format 1.3; this project needs 1.4 (the initial values of persisted"
				+ " group addresses): update the firmware.", en(() -> text(refusal)));
			assertNull(Deployer.formatRefusal("1.4", "C", image.getJson()));

			// The controller answers the reads: no read flag besides it.
			assertEquals(0, RuleReads.choose(flagless));
			update(() -> ((GroupAddress) owned).setRuntimePersist(false));
			OpenPoints.Point again = point(reads(OpenPoints.pointsOf(rule)), owned);
			assertEquals(List.of(RuleReads.CONTROLLER_KEEPS.id()), again.fixes().stream().map(f -> f.kind().id()).toList());

			// Without persistence: no initial value in the image, a warning at the field.
			RuntimeImage without = RuntimeImage.build(project, 2, Instant.EPOCH);
			assertFalse(datapoint(without, owned).containsKey("initial"));
			OpenPoints.Point warning = only(OpenPoints.points(project), OpenPoints.Kind.WARNING, owned);
			assertEquals("runtimeInitial", warning.field().getName());
			assertSame(owned, warning.datapoint());
			assertEquals("Only a datapoint kept across restarts has an initial value.", en(() -> text(warning.message())));
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * The fixes of the points without one before haumacher/ehome #250: the read flag of an object
	 * that does not send on the address is removed, or moved to the only sender; an object connected
	 * without sending is offered the controller keeping the value. A note of the image build about a
	 * group address is about it.
	 */
	public void testReadFlagNotSendingAndNotes() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		importSample("samples/KNX-Testsystem.knxproj");
		List<TLObject> projects = SharedData.newProjects(before);
		try {
			TLObject project = projects.get(0);
			List<TLObject> single = singleSenders(project);
			assertTrue(single.toString(), single.size() >= 3);
			TLObject sender = single.get(0);
			TLObject address = target(sender);
			TLObject other = single.get(1);
			TLObject untyped = target(single.get(2));
			// The object of another address listens on the address with its read flag; the sender has none.
			TLObject[] reader = new TLObject[1];
			update(() -> {
				clearReadFlag(sender);
				reader[0] = DeviceSettings.connect(GroupAddressConnections.device(other),
					GroupAddressConnections.object(other), address,
					((TLEnumeration) TLModelUtil.findType("ehome.physical:ConnectionType")).getClassifier("receive"));
				ObjectFlags.set(GroupAddressConnections.device(other), GroupAddressConnections.object(other), "canRead",
					Boolean.TRUE);
			});
			Rule rule = rule(project, "moved", "Moved", List.of(sender));
			OpenPoints.Point point = point(reads(OpenPoints.pointsOf(rule)), address);
			assertEquals(List.of(reader[0]), point.connections());
			assertEquals(List.of(RuleReads.REMOVE_READ_FLAG.id(), RuleReads.MOVE_READ_FLAG.id()),
				point.fixes().stream().map(f -> f.kind().id()).toList());
			String readerName = GroupAddressConnections.objectText(other) + "\" ("
				+ GroupAddressConnections.addressText(GroupAddressConnections.device(other)) + ")";
			assertEquals(en(() -> "Remove the read flag of \"" + readerName),
				en(() -> text(point.fixes().get(0).label())));
			assertEquals(en(() -> "Move the read flag of \"" + readerName + " to \""
				+ GroupAddressConnections.objectText(sender) + "\" ("
				+ GroupAddressConnections.addressText(GroupAddressConnections.device(sender)) + ")"),
				en(() -> text(point.fixes().get(1).label())));
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				assertNull(OpenPoints.apply(List.of(point), OpenPoints.choices(List.of(point)).get(1)));
				tx.commit();
			}
			assertEquals(List.of(sender), RuleReads.readers(address));
			assertEquals(List.of(), reads(OpenPoints.pointsOf(rule)));

			// Connected without sending: the sender gone, the listener left; the controller keeps the value.
			update(() -> {
				clearReadFlag(sender);
				DeviceSettings.disconnect(sender);
			});
			OpenPoints.Point notSending = point(reads(OpenPoints.pointsOf(rule)), address);
			assertEquals(List.of(reader[0]), notSending.connections());
			assertEquals(List.of(RuleReads.CONTROLLER_KEEPS.id()),
				notSending.fixes().stream().map(f -> f.kind().id()).toList());

			// A group address without a datapoint type: the note is about it.
			update(() -> {
				for (TLObject connection : GroupAddressConnections.connections(untyped)) {
					DeviceSettings.disconnect(connection);
				}
				((GroupAddress) untyped).setDatapointTypes(List.of());
			});
			OpenPoints.Point note = only(OpenPoints.points(project), OpenPoints.Kind.NOTE, untyped);
			assertSame(untyped, note.datapoint());
			Map<String, Object> row = OpenPoints.rows(List.of(note)).get(0);
			assertSame(untyped, row.get("datapoint"));
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/** The connections of the only senders of addresses with no other connection, in address order. */
	private static List<TLObject> singleSenders(TLObject project) {
		List<TLObject> result = new ArrayList<>();
		for (TLObject address : RuntimeFunctions.groupAddresses(project)) {
			List<TLObject> senders = senders(address);
			if (senders.size() == 1 && GroupAddressConnections.connections(address).size() == 1
				&& DatapointSettings.valueType(address) != null && RuntimeImage.timeMasterId(project, address) == null) {
				result.add(senders.get(0));
			}
		}
		return result;
	}

	/** The point about the given datapoint; fails unless there is one. */
	private static OpenPoints.Point point(List<OpenPoints.Point> points, TLObject datapoint) {
		return points.stream().filter(p -> p.datapoint() == datapoint).findFirst()
			.orElseThrow(() -> new AssertionError("No point about " + datapoint));
	}

	/** The datapoint of the image of the given group address. */
	private static Map<?, ?> datapoint(RuntimeImage image, TLObject address) {
		String id = GroupAddressIds.datapointId(address);
		for (Object entry : (List<?>) image.getJson().get("datapoints")) {
			if (entry instanceof Map<?, ?> dp && id.equals(dp.get("id"))) {
				return dp;
			}
		}
		throw new AssertionError("No datapoint " + id);
	}

	/** The point of the given kind about the given object; fails unless there is one. */
	private static OpenPoints.Point only(List<OpenPoints.Point> points, OpenPoints.Kind kind, TLObject obj) {
		List<OpenPoints.Point> result = points.stream().filter(p -> p.kind() == kind && p.object() == obj).toList();
		assertFalse(en(() -> points.stream().map(p -> p.kind() + ": " + text(p.message())).toList().toString()),
			result.isEmpty());
		return result.get(0);
	}

	/** The points about datapoints read that nobody can be asked for. */
	private static List<OpenPoints.Point> reads(List<OpenPoints.Point> points) {
		return points.stream().filter(p -> p.datapoint() != null).toList();
	}

	private static List<TLObject> withUnselected(List<TLObject> chosen, TLObject unselected) {
		List<TLObject> result = new ArrayList<>(chosen);
		result.add(unselected);
		return result;
	}

	/** A rule of the project with a reaction reading the address of each connection. */
	private static Rule rule(TLObject project, String id, String name, List<TLObject> connections) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			Rule rule = (Rule) RuleFunctions.create(project, "rules", runtime("Rule"));
			rule.setIdentifier(id);
			rule.setNameKey(ResKey.builder().add(Locale.ENGLISH, name).build());
			for (TLObject connection : connections) {
				Reaction reaction = reaction(rule);
				reaction.setCondition("@\"" + GroupAddressIds.datapointId(target(connection)) + "\"");
			}
			tx.commit();
			return rule;
		}
	}

	/** A new reaction of the rule, triggered by the start of the controller. */
	private static Reaction reaction(Rule rule) {
		Reaction result = (Reaction) RuleFunctions.create(rule, "reactions", runtime("Reaction"));
		RuleFunctions.create(result, "triggers", runtime("StartTrigger"));
		return result;
	}

	/** A project of its own with a rule reading a datapoint it does not have. */
	private static TLObject otherProject() {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			Project project = (Project) create("ehome.project:Project");
			project.setName("Open points elsewhere");
			project.setExtId("P-TEST-OPEN-POINTS");
			Rule rule = (Rule) RuleFunctions.create(project, "rules", runtime("Rule"));
			rule.setIdentifier("elsewhere");
			rule.setNameKey(ResKey.builder().add(Locale.ENGLISH, "Elsewhere").build());
			Reaction reaction = (Reaction) RuleFunctions.create(rule, "reactions", runtime("Reaction"));
			reaction.setCondition("@\"nowhere\"");
			tx.commit();
			return project;
		}
	}

	private static void clearReadFlag(TLObject connection) {
		ObjectFlags.set(GroupAddressConnections.device(connection), GroupAddressConnections.object(connection),
			"canRead", Boolean.FALSE);
	}

	/** The connections of the objects sending on the address. */
	private static List<TLObject> senders(TLObject address) {
		return GroupAddressConnections.connections(address).stream().filter(DatapointSettings::transmits).toList();
	}

	private static TLObject target(TLObject connection) {
		return ((Connection) connection).getTarget();
	}

	private static void update(Runnable change) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			change.run();
			tx.commit();
		}
	}

	private static String text(ResKey key) {
		return Resources.getInstance().getString(key);
	}

	/** The value in English: labels and messages are resolved in it. */
	private static <T> T en(Supplier<T> value) {
		TLContext context = TLContext.getContext();
		Locale before = context.getCurrentLocale();
		context.setCurrentLocale(Locale.ENGLISH);
		try {
			return value.get();
		} finally {
			context.setCurrentLocale(before);
		}
	}

	private static TLObject create(String type) {
		return ModelService.getInstance().getFactory().createObject((TLClass) TLModelUtil.findType(type));
	}

	private static TLClass runtime(String name) {
		return (TLClass) TLModelUtil.findType("ehome.runtime:" + name);
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestOpenPoints.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
