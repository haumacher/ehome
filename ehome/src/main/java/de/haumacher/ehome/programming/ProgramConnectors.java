/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.programming;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;

import de.haumacher.ehome.model.logical.GroupAddress;
import de.haumacher.ehome.model.operational.Interface;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.physical.Connection;
import de.haumacher.ehome.model.physical.ConnectionType;
import de.haumacher.ehome.model.physical.Connector;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.model.physical.EhomePhysicalFactory;
import de.haumacher.ehome.modules.ModuleParts;

/**
 * The connectors of a device whose program changed (haumacher/ehome #241): a connector of an object of another
 * program goes over to the object of the device's program with the same number, the number being what the object
 * is on the bus (the association table links group addresses to object numbers).
 *
 * <p>
 * The connector is bound to the object in effect of that number, with its connections and what the project entered
 * at it (flags, datapoint types, text, function). Where the device holds a connector of that object already, the
 * connections are added to it (a group address it is connected to already is not added again, and a second sending
 * connection receives) and the connector of the other program is deleted. A connector whose number has no object in
 * effect in the device's program stays as it is: it is reported as an object of another program
 * ({@link GroupAddressConnections}), so that its connections are removed or kept by a person, not silently lost.
 * </p>
 */
public final class ProgramConnectors {

	private ProgramConnectors() {
		// Static only.
	}

	/**
	 * Moves the connectors of the given device that belong to another program than the device's to the objects of
	 * the device's program with the same numbers.
	 */
	public static void carryOver(TLObject device) {
		Program program = DeviceConfiguration.program(device);
		if (program == null || !(device instanceof Device known)) {
			return;
		}
		DeviceConfiguration configuration = new DeviceConfiguration(device);
		Map<Integer, Interface> byNumber = new HashMap<>();
		for (Interface placed : configuration.getActiveInterfaces().values()) {
			byNumber.putIfAbsent(placed.getPort().getIndex(), placed);
		}
		for (Connector connector : new ArrayList<>(known.getConnectors())) {
			Interface placed = ModuleParts.port(connector);
			if (placed == null || program.equals(ModuleParts.programOf(placed))) {
				continue;
			}
			Interface target = byNumber.get(placed.getPort().getIndex());
			if (target == null) {
				continue;
			}
			Connector existing = connectorOf(known, target);
			if (existing == null) {
				ModuleParts.bind(connector, ModuleParts.PORT, target);
				connector.setActive(true);
			} else {
				merge(connector, existing);
				connector.tDelete();
			}
		}
	}

	private static Connector connectorOf(Device device, Interface placed) {
		for (Connector connector : device.getConnectors()) {
			Interface own = ModuleParts.port(connector);
			if (own != null && own.getPort().equals(placed.getPort())) {
				return connector;
			}
		}
		return null;
	}

	private static void merge(Connector from, Connector into) {
		List<GroupAddress> connected = new ArrayList<>();
		boolean sends = false;
		for (Connection connection : into.getConnections()) {
			connected.add(connection.getTarget());
			sends |= isSend(connection.getKind());
		}
		for (Connection connection : from.getConnections()) {
			GroupAddress address = connection.getTarget();
			if (address == null || connected.contains(address)) {
				continue;
			}
			TLClassifier kind = connection.getKind();
			if (isSend(kind) && sends) {
				kind = ConnectionType.receiveClassifier();
			}
			sends |= isSend(kind);
			Connection copy = EhomePhysicalFactory.getInstance().createConnection();
			copy.setKind(kind);
			copy.setTarget(address);
			into.addConnection(copy);
			connected.add(address);
		}
	}

	private static boolean isSend(TLClassifier kind) {
		return kind != null && ConnectionType.SEND_CLASSIFIER.equals(kind.getName());
	}

}
