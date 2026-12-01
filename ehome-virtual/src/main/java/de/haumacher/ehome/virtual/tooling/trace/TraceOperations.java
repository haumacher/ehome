/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.virtual.tooling.trace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.top_logic.basic.util.ResKey;

import de.haumacher.ehome.programming.download.DownloadPlan;
import de.haumacher.ehome.programming.download.LoadControls;
import de.haumacher.ehome.programming.download.MemoryChunk;
import de.haumacher.ehome.programming.download.Operation;

/**
 * Reads a trace as the {@link Operation}s of a download, and compares them with a plan.
 *
 * <p>
 * The operations are reconstructed from the services the device received, with the device's answers
 * as the values a check expects:
 * </p>
 * <ul>
 * <li><code>T_Connect</code>: {@link Operation.Connect}; <code>T_Disconnect</code> (from the
 * tool): {@link Operation.Disconnect}.</li>
 * <li><code>A_DeviceDescriptor_Read</code>: {@link Operation.CheckMask} with the mask the device
 * answered.</li>
 * <li><code>A_Authorize_Request</code>: {@link Operation.Authorize} with its key.</li>
 * <li><code>A_PropertyValue_Write</code> of 10 bytes into property 5: {@link Operation.LoadControl}
 * (the load state machine is the object, the expected state the one answered); the reads of
 * property 5 of the same object right after it (polls of the state) belong to it, the last state
 * read is the one expected. Any other property write: {@link Operation.WriteProperty}.</li>
 * <li><code>A_PropertyValue_Read</code>: {@link Operation.CompareProperty} with the value
 * answered.</li>
 * <li><code>A_Memory_Write</code> of {@value LoadControls#MEMORY_RECORD_LENGTH} bytes followed by reads
 * of one byte at one address: {@link Operation.MemoryLoadControl} (mask 7.1: the record of a load
 * control, the reads of its load state; the load state machine is the high nibble of the record, the
 * expected state the last one read). Any other <code>A_Memory_Write</code>:
 * {@link Operation.WriteMemory}, verified if a read of the same range follows; any other
 * <code>A_Memory_Read</code>: {@link Operation.CompareMemory} with the bytes answered.</li>
 * <li><code>A_Restart</code>: {@link Operation.Restart}, together with the tool's
 * <code>T_Disconnect</code> right after it (the restart ends the connection);
 * <code>A_IndividualAddress_Write</code>:
 * {@link Operation.WriteIndividualAddress}.</li>
 * <li>Any other service the device received: {@link Operation.Skip} naming it, so that nothing is
 * left out.</li>
 * </ul>
 * <p>
 * Acknowledgements (<code>T_Ack</code>, <code>T_Nak</code>), repetitions (a service in a connection
 * with the sequence number of the one before it) and the events of the device itself are part of the
 * transport, not operations. The step labels and the names of the memory blocks are not on the wire: the reconstructed
 * operations have empty ones, and {@link #signature(Operation)} leaves them out.
 * </p>
 */
public class TraceOperations {

	/**
	 * The operations of a trace.
	 */
	public static List<Operation> operations(List<TraceEntry> entries) {
		List<Operation> result = new ArrayList<>();
		List<TraceEntry> requests = new ArrayList<>();
		Map<Integer, Integer> lastSequence = new HashMap<>();
		for (TraceEntry entry : entries) {
			if (!entry.incoming() || acknowledgement(entry)) {
				continue;
			}
			if (TraceEntry.T_CONNECT.equals(entry.service()) || TraceEntry.T_DISCONNECT.equals(entry.service())) {
				lastSequence.remove(entry.source());
			} else if (entry.sequence() != null) {
				// A repetition (the tool got no acknowledgement in time) carries the sequence number of
				// the service before it: one service on the wire twice.
				if (entry.sequence().equals(lastSequence.put(entry.source(), entry.sequence()))) {
					continue;
				}
			}
			requests.add(entry);
		}
		int n = 0;
		while (n < requests.size()) {
			TraceEntry request = requests.get(n);
			TraceEntry answer = answer(entries, request);
			switch (request.service()) {
				case TraceEntry.T_CONNECT:
					result.add(new Operation.Connect(""));
					break;
				case TraceEntry.T_DISCONNECT:
					result.add(new Operation.Disconnect(""));
					break;
				case TraceEntry.DESCRIPTOR_READ: {
					byte[] mask = answer == null ? new byte[0] : answer.data();
					int value = mask.length == 2 ? (mask[0] & 0xFF) << 8 | mask[1] & 0xFF : -1;
					result.add(new Operation.CheckMask("", new int[] { value }));
					break;
				}
				case TraceEntry.AUTHORIZE_REQUEST:
					result.add(new Operation.Authorize("", HexFormat.of().parseHex(request.field(TraceEntry.KEY))));
					break;
				case TraceEntry.PROPERTY_WRITE: {
					int object = request.number(TraceEntry.OBJECT);
					int property = request.number(TraceEntry.PROPERTY);
					byte[] data = request.data();
					if (property == LoadControls.PID_LOAD_STATE_CONTROL && data.length == LoadControls.LENGTH) {
						int state = state(answer);
						while (n + 1 < requests.size() && isStateRead(requests.get(n + 1), object)) {
							n++;
							state = state(answer(entries, requests.get(n)));
						}
						result.add(new Operation.LoadControl("", object, object, data, state));
					} else {
						result.add(new Operation.WriteProperty("", ResKey.text(""), object, property, request.number(TraceEntry.START),
							request.number(TraceEntry.COUNT), data));
					}
					break;
				}
				case TraceEntry.PROPERTY_READ:
					result.add(new Operation.CompareProperty("", request.number(TraceEntry.OBJECT),
						request.number(TraceEntry.PROPERTY), request.number(TraceEntry.START), request.number(TraceEntry.COUNT),
						answer == null ? new byte[0] : answer.data()));
					break;
				case TraceEntry.MEMORY_WRITE: {
					int address = request.number(TraceEntry.ADDRESS);
					byte[] data = request.data();
					if (data.length == LoadControls.MEMORY_RECORD_LENGTH && n + 1 < requests.size()
						&& isStateRead(requests.get(n + 1))) {
						int status = requests.get(n + 1).number(TraceEntry.ADDRESS);
						int state = -1;
						while (n + 1 < requests.size() && isStateRead(requests.get(n + 1))
							&& requests.get(n + 1).number(TraceEntry.ADDRESS) == status) {
							n++;
							state = state(answer(entries, requests.get(n)));
						}
						result.add(new Operation.MemoryLoadControl("", LoadControls.memoryStateMachine(data), address, status,
							LoadControls.memoryControl(data), state));
						break;
					}
					boolean verify = n + 1 < requests.size() && isMemoryRead(requests.get(n + 1), address, data.length);
					if (verify) {
						n++;
					}
					result.add(new Operation.WriteMemory("", ResKey.text(""), address, data, verify));
					break;
				}
				case TraceEntry.MEMORY_READ:
					result.add(new Operation.CompareMemory("", request.number(TraceEntry.ADDRESS),
						answer == null ? new byte[0] : answer.data()));
					break;
				case TraceEntry.RESTART:
					result.add(new Operation.Restart(""));
					// The restart ends the connection; the tool's disconnect right after it belongs to it.
					if (n + 1 < requests.size() && TraceEntry.T_DISCONNECT.equals(requests.get(n + 1).service())) {
						n++;
					}
					break;
				case TraceEntry.INDIVIDUAL_ADDRESS_WRITE:
					result.add(new Operation.WriteIndividualAddress("",
						TraceFormat.parseIndividual(request.field(TraceEntry.INDIVIDUAL))));
					break;
				default:
					result.add(new Operation.Skip("", ResKey.text("the service " + request.service() + " " + request.fields())));
			}
			n++;
		}
		return result;
	}

	/**
	 * The operations of a plan that are visible on the wire: without delays, steps not executed and
	 * disconnects while no connection is open (after a restart, which ends the connection, see
	 * {@link de.haumacher.ehome.programming.download.DeviceAccess#restart()}). A memory write without
	 * verification followed by the comparison of the same bytes (BCU 2, mask 2.0: RunError FF, then
	 * <code>CompareMem</code> of it) is on the wire what a verified write is; the checks of a download of the
	 * parameters only are the reads they make.
	 */
	public static List<Operation> visible(List<Operation> plan) {
		return visible(plan, Map.of());
	}

	/**
	 * The operations of a plan that are visible on the wire, see {@link #visible(List)}, the relative segments of
	 * System B (haumacher/ehome #236) at the given starts the device placed them at, by load state machine: the read
	 * of a segment's start is the read of its table reference (property 7) answering that start, a write or
	 * comparison of relative memory one of memory there (the start read before, where the plan has not read it). The
	 * read of a property to compare it later, and that comparison, are reads of the property whatever it holds.
	 */
	public static List<Operation> visible(List<Operation> plan, Map<Integer, Integer> starts) {
		List<Operation> result = new ArrayList<>();
		boolean connected = false;
		Set<Integer> read = new HashSet<>();
		for (int n = 0; n < plan.size(); n++) {
			Operation operation = plan.get(n);
			if (operation instanceof Operation.ReadSegmentStart start) {
				read.add(start.stateMachine());
				operation = startRead(start.step(), start.stateMachine(), starts);
			} else if (operation instanceof Operation.WriteRelativeMemory write && starts.containsKey(write.stateMachine())) {
				if (read.add(write.stateMachine())) {
					result.add(startRead(write.step(), write.stateMachine(), starts));
				}
				operation = new Operation.WriteMemory(write.step(), write.what(),
					starts.get(write.stateMachine()) + write.offset(), write.data(), write.verify());
			} else if (operation instanceof Operation.CompareRelativeMemory compare
				&& starts.containsKey(compare.stateMachine())) {
				if (read.add(compare.stateMachine())) {
					result.add(startRead(compare.step(), compare.stateMachine(), starts));
				}
				operation = new Operation.CompareMemory(compare.step(), starts.get(compare.stateMachine()) + compare.offset(),
					compare.expected(), compare.mask(), compare.inverted());
			} else if (operation instanceof Operation.RememberProperty remember) {
				operation = anyValue(remember.step(), remember.objectIndex(), remember.propertyId());
			} else if (operation instanceof Operation.CompareRememberedProperty compare) {
				operation = anyValue(compare.step(), compare.objectIndex(), compare.propertyId());
			}
			if (operation instanceof Operation.Delay || operation instanceof Operation.Skip) {
				continue;
			}
			if (operation instanceof Operation.WriteMemory write && !write.verify() && n + 1 < plan.size()
				&& plan.get(n + 1) instanceof Operation.CompareMemory compare && compare.address() == write.address()
				&& Arrays.equals(compare.expected(), write.data())) {
				operation = new Operation.WriteMemory(write.step(), write.what(), write.address(), write.data(), true);
				n++;
			}
			if (operation instanceof Operation.CheckApplicationMemory check) {
				// The reads of the code, in standard frames (haumacher/ehome #224).
				byte[] expected = check.expected();
				for (int from = 0; from < expected.length; from += MemoryChunk.STANDARD) {
					int to = Math.min(expected.length, from + MemoryChunk.STANDARD);
					result.add(new Operation.CompareMemory(check.step(), check.address() + from,
						Arrays.copyOfRange(expected, from, to)));
				}
				connected = true;
				continue;
			}
			operation = onWire(operation);
			if (operation instanceof Operation.Disconnect) {
				if (!connected) {
					continue;
				}
				connected = false;
			} else if (operation instanceof Operation.Restart) {
				connected = false;
			} else if (!(operation instanceof Operation.WriteIndividualAddress)) {
				connected = true;
			}
			result.add(operation);
		}
		return result;
	}

	/**
	 * The read of the table reference of a load state machine, answering the given start.
	 */
	private static Operation startRead(String step, int stateMachine, Map<Integer, Integer> starts) {
		Integer start = starts.get(stateMachine);
		byte[] value = start == null ? new byte[0] : new byte[] { (byte) (start >>> 24), (byte) (start >>> 16),
			(byte) (start >>> 8), (byte) start.intValue() };
		return new Operation.CompareProperty(step, stateMachine, LoadControls.PID_TABLE_REFERENCE, 1, 1, value);
	}

	/**
	 * The read of a property whatever its value (of at most 4 bytes): a comparison under a mask of no bits.
	 */
	private static Operation anyValue(String step, int object, int property) {
		return new Operation.CompareProperty(step, object, property, 1, 1, new byte[4], new byte[4], false);
	}

	/**
	 * A check of a download of the parameters only as it shows on the wire: the read of the program
	 * version, a load state (property or memory) or the code, with the value expected.
	 */
	private static Operation onWire(Operation operation) {
		if (operation instanceof Operation.CheckProgramVersion check) {
			return new Operation.CompareProperty(check.step(), check.objectIndex(), check.propertyId(), 1, 1,
				check.expected());
		}
		if (operation instanceof Operation.CheckProgramIdentity check) {
			return new Operation.CompareMemory(check.step(), check.address(), check.expected());
		}
		if (operation instanceof Operation.CheckLoadState check) {
			byte[] loaded = { (byte) LoadControls.STATE_LOADED };
			return check.objectIndex() != null
				? new Operation.CompareProperty(check.step(), check.objectIndex(), LoadControls.PID_LOAD_STATE_CONTROL, 1, 1,
					loaded)
				: new Operation.CompareMemory(check.step(), check.status(), loaded);
		}
		return operation;
	}

	/**
	 * Compares the operations of a plan with those recorded.
	 *
	 * @return The differences for a person, empty if the trace performs the plan operation by
	 *         operation.
	 */
	public static List<String> compare(List<Operation> plan, List<Operation> recorded) {
		return compare(plan, recorded, Map.of());
	}

	/**
	 * Compares the operations of a plan with those recorded, the relative segments (System B) at the given starts,
	 * see {@link #visible(List, Map)}.
	 *
	 * @return The differences for a person, empty if the trace performs the plan operation by operation.
	 */
	public static List<String> compare(List<Operation> plan, List<Operation> recorded, Map<Integer, Integer> starts) {
		List<Operation> expected = visible(plan, starts);
		List<String> result = new ArrayList<>();
		int count = Math.max(expected.size(), recorded.size());
		for (int n = 0; n < count; n++) {
			Operation planned = n < expected.size() ? expected.get(n) : null;
			Operation actual = n < recorded.size() ? recorded.get(n) : null;
			if (planned == null || actual == null || !matches(planned, actual)) {
				result.add((n + 1) + ". planned: " + (planned == null ? "-" : signature(planned)) + ", recorded: "
					+ (actual == null ? "-" : signature(actual)));
			}
		}
		return result;
	}

	/**
	 * Whether a recorded operation performs the planned one: the same signature; a mask check
	 * answered with one of the planned masks; a property comparison whose answer starts with the
	 * expected value (the rest of the longer one zero, as the executor compares); a comparison of memory
	 * at the planned address whose answer the planned comparison accepts. A comparison with a mask or
	 * inverted judges the answer as the executor does ({@link Operation.CompareProperty#comparison()},
	 * haumacher/ehome #234).
	 */
	public static boolean matches(Operation planned, Operation recorded) {
		if (planned instanceof Operation.CheckMask check && recorded instanceof Operation.CheckMask read) {
			return Arrays.stream(check.masks()).anyMatch(m -> m == read.masks()[0]);
		}
		if (planned instanceof Operation.CheckManufacturer check && recorded instanceof Operation.CompareProperty read) {
			// The read of the manufacturer (haumacher/ehome #224); of the application loaded, also a
			// device without one (no value, 0000 or FFFF).
			if (check.objectIndex() != read.objectIndex() || check.propertyId() != read.propertyId() || read.start() != 1
				|| read.count() != 1) {
				return false;
			}
			byte[] value = read.expected();
			int manufacturer = value.length < 2 ? -1 : (value[0] & 0xFF) << 8 | value[1] & 0xFF;
			return manufacturer == check.manufacturer()
				|| check.application() && (manufacturer == -1 || manufacturer == 0 || manufacturer == 0xFFFF);
		}
		if (planned instanceof Operation.CompareProperty compare && recorded instanceof Operation.CompareProperty read) {
			return compare.objectIndex() == read.objectIndex() && compare.propertyId() == read.propertyId()
				&& compare.start() == read.start() && compare.count() == read.count()
				&& compare.comparison().succeeds(read.expected(), true);
		}
		if (planned instanceof Operation.CompareMemory compare && recorded instanceof Operation.CompareMemory read) {
			return compare.address() == read.address() && compare.comparison().succeeds(read.expected(), false);
		}
		return signature(planned).equals(signature(recorded));
	}

	/**
	 * An operation as it shows on the wire, without the step label and the name of the memory block.
	 */
	public static String signature(Operation operation) {
		if (operation instanceof Operation.Connect) {
			return "Connect";
		}
		if (operation instanceof Operation.Disconnect) {
			return "Disconnect";
		}
		if (operation instanceof Operation.CheckMask check) {
			StringBuilder result = new StringBuilder("CheckMask");
			for (int mask : check.masks()) {
				result.append(String.format(" %04X", mask & 0xFFFF));
			}
			return result.toString();
		}
		if (operation instanceof Operation.Authorize authorize) {
			return "Authorize " + TraceFormat.hex(authorize.key());
		}
		if (operation instanceof Operation.CheckManufacturer check) {
			return "CheckManufacturer " + check.objectIndex() + "/" + check.propertyId() + " "
				+ String.format("%04X", check.manufacturer());
		}
		if (operation instanceof Operation.CompareProperty compare) {
			return "CompareProperty " + compare.objectIndex() + "/" + compare.propertyId() + " " + compare.start() + "+"
				+ compare.count() + " " + TraceFormat.hex(compare.expected());
		}
		if (operation instanceof Operation.LoadControl control) {
			return "LoadControl " + control.objectIndex() + " " + TraceFormat.hex(control.control()) + " -> "
				+ control.expectedState();
		}
		if (operation instanceof Operation.MemoryLoadControl control) {
			return String.format("MemoryLoadControl %04X %s %04X -> %d", control.address(), TraceFormat.hex(control.record()),
				control.status(), control.expectedState());
		}
		if (operation instanceof Operation.WriteMemory write) {
			return String.format("WriteMemory %04X %s%s", write.address(), TraceFormat.hex(write.data()),
				write.verify() ? " verified" : "");
		}
		if (operation instanceof Operation.CompareMemory compare) {
			return String.format("CompareMemory %04X %s", compare.address(), TraceFormat.hex(compare.expected()));
		}
		if (operation instanceof Operation.WriteProperty write) {
			return "WriteProperty " + write.objectIndex() + "/" + write.propertyId() + " " + write.start() + "+"
				+ write.count() + " " + TraceFormat.hex(write.data());
		}
		if (operation instanceof Operation.Restart) {
			return "Restart";
		}
		if (operation instanceof Operation.Delay delay) {
			return "Delay " + delay.milliseconds();
		}
		if (operation instanceof Operation.Skip skip) {
			return "Skip " + DownloadPlan.english(skip.reason());
		}
		if (operation instanceof Operation.WriteIndividualAddress write) {
			return "WriteIndividualAddress " + TraceFormat.individual(write.address());
		}
		return operation.describe();
	}

	/**
	 * The answer of the device to a request: the next response the device sent to the requester
	 * after it, before the requester's next request.
	 */
	private static TraceEntry answer(List<TraceEntry> entries, TraceEntry request) {
		String response = responseOf(request.service());
		if (response == null) {
			return null;
		}
		int index = entries.indexOf(request);
		for (int n = index + 1; n < entries.size(); n++) {
			TraceEntry entry = entries.get(n);
			if (entry.incoming() && entry.source() == request.source() && !entry.service().startsWith("T_")) {
				return null;
			}
			if (entry.outgoing() && entry.destination() == request.source() && response.equals(entry.service())) {
				return entry;
			}
		}
		return null;
	}

	/**
	 * Whether the entry is an acknowledgement of the transport layer, part of the connection, not an
	 * operation.
	 */
	private static boolean acknowledgement(TraceEntry entry) {
		return TraceEntry.T_ACK.equals(entry.service()) || TraceEntry.T_NAK.equals(entry.service());
	}

	private static String responseOf(String service) {
		switch (service) {
			case TraceEntry.DESCRIPTOR_READ:
				return TraceEntry.DESCRIPTOR_RESPONSE;
			case TraceEntry.PROPERTY_READ:
			case TraceEntry.PROPERTY_WRITE:
				return TraceEntry.PROPERTY_RESPONSE;
			case TraceEntry.MEMORY_READ:
				return TraceEntry.MEMORY_RESPONSE;
			default:
				return null;
		}
	}

	private static int state(TraceEntry answer) {
		if (answer == null) {
			return -1;
		}
		byte[] data = answer.data();
		return data.length == 1 ? data[0] & 0xFF : -1;
	}

	private static boolean isStateRead(TraceEntry request, int object) {
		return TraceEntry.PROPERTY_READ.equals(request.service()) && request.number(TraceEntry.OBJECT) == object
			&& request.number(TraceEntry.PROPERTY) == LoadControls.PID_LOAD_STATE_CONTROL;
	}

	/**
	 * Whether the request reads one byte of memory: the load state of a load state machine in memory.
	 */
	private static boolean isStateRead(TraceEntry request) {
		return TraceEntry.MEMORY_READ.equals(request.service()) && request.number(TraceEntry.COUNT) == 1;
	}

	private static boolean isMemoryRead(TraceEntry request, int address, int length) {
		return TraceEntry.MEMORY_READ.equals(request.service()) && request.number(TraceEntry.ADDRESS) == address
			&& request.number(TraceEntry.COUNT) == length;
	}

}
