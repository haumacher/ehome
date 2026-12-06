/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.scan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLModule;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.ehome.model.catalog.Manufacturer;
import de.haumacher.ehome.model.catalog.ManufacturerRoot;
import de.haumacher.ehome.model.catalog.Product;
import de.haumacher.ehome.model.catalog.ProgramAssignment;
import de.haumacher.ehome.model.catalog.Variant;
import de.haumacher.ehome.model.operational.LoadProcedure;
import de.haumacher.ehome.model.operational.LoadStep;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.LoadProcedures;
import de.haumacher.ehome.programming.ParameterEncoding;
import de.haumacher.ehome.programming.download.DownloadPlan;

/**
 * Matches a device found on the bus ({@link FoundDevice}) against the catalog: which application
 * program it runs and which product it is.
 *
 * <ul>
 * <li>The manufacturer by its KNX ID (<code>ehome.catalog:Manufacturer#id</code>, else the ID in its
 * external ID <code>M-xxxx</code>).</li>
 * <li>The program by manufacturer, application number and version, the program version the device
 * reports; several programs differing in the hash part of their ID are all candidates. A program for
 * another mask version than the device's descriptor is no candidate, nor one whose load procedure
 * compares the hardware type (property 78) with another value than the device reports.</li>
 * <li>The product by the order info the device reports, where it starts with the order number of a
 * variant (<code>ehome.catalog:Variant#orderNumber</code>); otherwise every variant of a product
 * carrying the program (<code>ehome.catalog:ProgramAssignment</code>).</li>
 * <li>A device without program version (a gateway read through KNXnet/IP local device management)
 * by manufacturer and order info alone: the programs the products of the variants carry.</li>
 * </ul>
 *
 * <p>
 * Without a candidate the device is unidentified: its program (or manufacturer) is not in the
 * catalog. Taken over, it becomes a stub in its line, which "Assign" matches again after an import of
 * product data ({@link DeviceStubs}, haumacher/ehome #183).
 * </p>
 */
public class CatalogMatch {

	/** The number of bytes of the hardware type (device object, property 78). */
	public static final int HARDWARE_TYPE_LENGTH = 6;

	/**
	 * The kind of a match.
	 */
	public enum Kind {
		/** Exactly one candidate. */
		UNIQUE,

		/** Several candidates, the user chooses. */
		CHOICE,

		/** No candidate. */
		UNIDENTIFIED;
	}

	/**
	 * A possible identity of a device: a program and a product variant carrying it.
	 *
	 * @param program
	 *        The application program.
	 * @param assignment
	 *        The assignment of the program to the product (<code>ehome.catalog:ProgramAssignment</code>).
	 * @param variant
	 *        The variant of the product (<code>ehome.catalog:Variant</code>).
	 */
	public record Candidate(Program program, TLObject assignment, TLObject variant) {

		/**
		 * The candidate for a person: product, order number and program ID.
		 */
		public String label() {
			Object orderNumber = ((Variant) variant).getOrderNumber();
			Product product = (Product) variant.tContainer();
			Object productName = product == null ? null : product.getName();
			return (productName == null ? "?" : productName) + (orderNumber == null ? "" : " (" + orderNumber + ")")
				+ ", " + program.getExtId();
		}
	}

	/**
	 * The outcome of matching a device.
	 *
	 * @param kind
	 *        Unique, a choice, or unidentified.
	 * @param candidates
	 *        The candidates.
	 * @param reasonKey
	 *        For an unidentified device why, for a person; otherwise <code>null</code>.
	 */
	public record Match(Kind kind, List<Candidate> candidates, ResKey reasonKey) {

		/**
		 * The {@link #reasonKey()} in English, for the log; <code>null</code> for an identified
		 * device.
		 */
		public String reason() {
			return reasonKey == null ? null : DownloadPlan.english(reasonKey);
		}
	}

	/**
	 * Matches a device found on the bus of a project against the catalog, preferring what the project
	 * says: where the catalog offers several candidates (e.g. several editions of the same program,
	 * imported from different exports of a project) and the project has a device at the address that
	 * runs one of them, that one (of the device's product variant, if it is among them) is the match.
	 */
	public static Match match(TLObject project, FoundDevice found) {
		Match match = match(found);
		if (match.kind() != Kind.CHOICE || project == null) {
			return match;
		}
		TLObject device = InstallationBuilder.device(project, found.address());
		if (!DeviceStubs.isDevice(device)) {
			// No device, or the stub of a device not identified before: it names no program.
			return match;
		}
		ProgramAssignment assignment = ((Device) device).getProgram();
		List<Candidate> same = match.candidates().stream().filter(c -> c.assignment() == assignment).toList();
		if (same.isEmpty()) {
			Program program = DeviceConfiguration.program(device);
			same = match.candidates().stream().filter(c -> c.program() == program).toList();
		}
		if (same.isEmpty()) {
			return match;
		}
		Variant variant = ((Device) device).getType();
		List<Candidate> sameVariant = same.stream().filter(c -> c.variant() == variant).toList();
		if (!sameVariant.isEmpty()) {
			same = sameVariant;
		}
		return new Match(same.size() == 1 ? Kind.UNIQUE : Kind.CHOICE, same, null);
	}

	/**
	 * Matches a device against the catalog.
	 */
	public static Match match(FoundDevice device) {
		Integer manufacturerId = device.programManufacturer();
		if (manufacturerId == null) {
			return byOrderInfo(device);
		}
		Manufacturer manufacturer = (Manufacturer) manufacturer(manufacturerId.intValue());
		if (manufacturer == null) {
			return new Match(Kind.UNIDENTIFIED, List.of(),
				I18NConstants.UNIDENTIFIED_MANUFACTURER__MANUFACTURER.fill(String.format("M-%04X", manufacturerId)));
		}
		List<Program> programs = new ArrayList<>();
		List<ResKey> excluded = new ArrayList<>();
		for (Object element : manufacturer.getPrograms()) {
			if (!(element instanceof Program program)) {
				continue;
			}
			if (!Objects.equals(program.getApplicationNumber(), device.applicationNumber())
				|| !Objects.equals(program.getApplicationVersion(), device.applicationVersion())) {
				continue;
			}
			ResKey exclusion = exclusion(program, device);
			if (exclusion != null) {
				excluded.add(exclusion);
				continue;
			}
			programs.add(program);
		}
		if (programs.isEmpty()) {
			String number = String.format("%04X", device.applicationNumber());
			String version = String.format("%02X", device.applicationVersion());
			String manufacturerText = String.format("M-%04X", manufacturerId);
			ResKey reason = excluded.isEmpty()
				? I18NConstants.UNIDENTIFIED_PROGRAM__NUMBER_VERSION_MANUFACTURER.fill(number, version, manufacturerText)
				: I18NConstants.UNIDENTIFIED_PROGRAM_EXCLUDED__NUMBER_VERSION_MANUFACTURER_EXCLUDED.fill(number, version,
					manufacturerText, join(excluded));
			return new Match(Kind.UNIDENTIFIED, List.of(), reason);
		}

		List<Candidate> candidates = new ArrayList<>();
		for (Product hardware : manufacturer.getProducts()) {
			for (ProgramAssignment programAssignment : hardware.getPrograms()) {
				if (!programs.contains(programAssignment.getProgram())) {
					continue;
				}
				for (Variant variant : hardware.getVariants()) {
					candidates.add(new Candidate(programAssignment.getProgram(), programAssignment, variant));
				}
			}
		}
		if (candidates.isEmpty()) {
			return new Match(Kind.UNIDENTIFIED, List.of(),
				I18NConstants.UNIDENTIFIED_NO_PRODUCT__PROGRAM.fill(programs.get(0).getExtId()));
		}
		candidates = preferOrdered(candidates, device);
		return new Match(candidates.size() == 1 ? Kind.UNIQUE : Kind.CHOICE, candidates, null);
	}

	/**
	 * Why the given program is no candidate for the given device, <code>null</code> if it is one: a
	 * program for another mask version than the device's descriptor, or one whose load procedure
	 * compares the hardware type (property 78) with another value than the device reports.
	 */
	private static ResKey exclusion(Program program, FoundDevice device) {
		if (device.descriptor() != null && program.getMask() != null
			&& program.getMask().getNumber() != device.descriptor().intValue()) {
			return I18NConstants.EXCLUDED_MASK__PROGRAM_MASK.fill(program.getExtId(),
				String.format("%04X", program.getMask().getNumber()));
		}
		byte[] hardware = comparedHardwareType(program);
		if (hardware != null && device.hardwareType() != null && !samePadded(hardware, device.hardwareType())) {
			return I18NConstants.EXCLUDED_HARDWARE__PROGRAM_TYPE.fill(program.getExtId(), FoundDevice.hex(hardware));
		}
		return null;
	}

	/**
	 * The given candidates, of the variants the order info of the device names where it names some
	 * (all of them otherwise), sorted by their {@link Candidate#label()}.
	 */
	private static List<Candidate> preferOrdered(List<Candidate> candidates, FoundDevice device) {
		if (device.orderNumber() != null) {
			String order = normalize(device.orderNumber());
			List<Candidate> ordered = candidates.stream()
				.filter(c -> ordered(c.variant(), order))
				.toList();
			if (!ordered.isEmpty()) {
				candidates = ordered;
			}
		}
		List<Candidate> result = new ArrayList<>(candidates);
		result.sort((a, b) -> a.label().compareTo(b.label()));
		return result;
	}

	/**
	 * What a device may be that the catalog does not identify (haumacher/ehome #244), for a person to
	 * choose from: every product of its manufacturer with each program the product carries, one
	 * candidate per variant, narrowed by what the device reported as {@link #match(FoundDevice)}
	 * narrows (no program for another mask version, none comparing another hardware type, the variants
	 * its order info names where it names some).
	 *
	 * <p>
	 * Reads the catalog of the device's manufacturer only.
	 * </p>
	 *
	 * @return The candidates: first those of the application the device reports (in another version
	 *         than it reports, which the catalog does not have), then the others, each sorted by their
	 *         {@link Candidate#label()}; none if the device reports no manufacturer or one the catalog
	 *         does not know.
	 */
	public static List<Candidate> byManufacturer(FoundDevice device) {
		Integer manufacturerId = device.manufacturerId() != null ? device.manufacturerId() : device.programManufacturer();
		if (manufacturerId == null) {
			return List.of();
		}
		Manufacturer manufacturer = (Manufacturer) manufacturer(manufacturerId.intValue());
		if (manufacturer == null) {
			return List.of();
		}
		Map<Program, Boolean> offered = new HashMap<>();
		List<Candidate> candidates = new ArrayList<>();
		for (Product hardware : manufacturer.getProducts()) {
			for (ProgramAssignment programAssignment : hardware.getPrograms()) {
				if (!(programAssignment.getProgram() instanceof Program program)
					|| !offered.computeIfAbsent(program, p -> exclusion(p, device) == null).booleanValue()) {
					continue;
				}
				for (Variant variant : hardware.getVariants()) {
					candidates.add(new Candidate(program, programAssignment, variant));
				}
			}
		}
		List<Candidate> result = preferOrdered(candidates, device);
		Integer application = device.applicationNumber();
		if (application != null) {
			// Stable: the order of the labels stays within both parts.
			result.sort(Comparator.comparing((Candidate c) -> !application.equals(c.program().getApplicationNumber())));
		}
		return result;
	}

	/**
	 * Matches a device that reports no program version (a gateway read through local device
	 * management has no application object) by its manufacturer and order info: the variants whose
	 * order number the order info starts with, with the programs their products carry.
	 */
	private static Match byOrderInfo(FoundDevice device) {
		if (device.manufacturerId() == null || device.orderInfo() == null) {
			return new Match(Kind.UNIDENTIFIED, List.of(), I18NConstants.UNIDENTIFIED_NO_IDENTITY);
		}
		Manufacturer manufacturer = (Manufacturer) manufacturer(device.manufacturerId().intValue());
		if (manufacturer == null) {
			return new Match(Kind.UNIDENTIFIED, List.of(),
				I18NConstants.UNIDENTIFIED_MANUFACTURER__MANUFACTURER.fill(String.format("M-%04X", device.manufacturerId())));
		}
		String order = device.orderNumber() == null ? null : normalize(device.orderNumber());
		List<Candidate> candidates = new ArrayList<>();
		for (Product hardware : manufacturer.getProducts()) {
			for (Variant variant : hardware.getVariants()) {
				if (order == null || !ordered(variant, order)) {
					continue;
				}
				for (ProgramAssignment programAssignment : hardware.getPrograms()) {
					if (programAssignment.getProgram() instanceof Program program) {
						candidates.add(new Candidate(program, programAssignment, variant));
					}
				}
			}
		}
		if (candidates.isEmpty()) {
			return new Match(Kind.UNIDENTIFIED, List.of(),
				I18NConstants.UNIDENTIFIED_ORDER__MANUFACTURER_ORDER.fill(manufacturer.getName(), device.orderInfo()));
		}
		candidates.sort((a, b) -> a.label().compareTo(b.label()));
		return new Match(candidates.size() == 1 ? Kind.UNIQUE : Kind.CHOICE, candidates, null);
	}

	/**
	 * Whether the order info a device reports names the given order number: it starts with it,
	 * blanks and case aside (devices pad it, e.g. <code>N000402000</code> for <code>N000402</code>).
	 */
	public static boolean sameOrder(String orderInfo, String orderNumber) {
		return !normalize(orderNumber).isEmpty() && normalize(orderInfo).startsWith(normalize(orderNumber));
	}

	/**
	 * Whether the order info a device reports (normalized) names the given variant: it starts with
	 * the variant's order number (devices pad it, e.g. <code>N000402000</code> for
	 * <code>N000402</code>).
	 */
	private static boolean ordered(TLObject variant, String order) {
		return ((Variant) variant).getOrderNumber() instanceof String number && !normalize(number).isEmpty()
			&& order.startsWith(normalize(number));
	}

	/**
	 * The manufacturer of the catalog with the given KNX ID, <code>null</code> if there is none.
	 */
	public static TLObject manufacturer(int id) {
		TLModule module = TLModelUtil.findType("ehome.catalog:ManufacturerRoot").getModule();
		TLObject root = module.getSingleton(TLModule.DEFAULT_SINGLETON_NAME);
		if (root == null) {
			return null;
		}
		String extId = String.format("M-%04X", id);
		TLObject byExtId = null;
		for (Manufacturer manufacturer : ((ManufacturerRoot) root).getManufacturers()) {
			if (manufacturer.getId() instanceof Integer knxId) {
				if (knxId.intValue() == id) {
					return manufacturer;
				}
			} else if (extId.equals(manufacturer.getExtId())) {
				byExtId = manufacturer;
			}
		}
		return byExtId;
	}

	/**
	 * The hardware type the load procedure of a program compares (a <code>CompareProp</code> of
	 * property 78 comparing every bit, not inverted: {@link LoadStep#comparesValue()}), <code>null</code> if it
	 * compares none.
	 *
	 * <p>
	 * A property of the program, read without a device (a device found by a scan is identified by it): of
	 * the steps in a case of a switch among the steps (haumacher/ehome #230), the first in the order of the
	 * document counts, whatever the condition of its case ({@link LoadProcedures#all(List)}).
	 * </p>
	 */
	public static byte[] comparedHardwareType(Program program) {
		for (LoadProcedure procedure : program.getLoadProcedures()) {
			for (LoadStep step : LoadProcedures.all(procedure.getSteps())) {
				if (step.getKind() != null && "CompareProp".equals(step.getKind().getName())
					&& step.getPropertyId() != null && step.getPropertyId().intValue() == BusScanner.PID_HARDWARE_TYPE
					&& (step.getObjectIndex() == null || step.getObjectIndex().intValue() == 0) && step.comparesValue()) {
					return ParameterEncoding.toBytes(step.getInlineData());
				}
			}
		}
		return null;
	}

	/**
	 * The hardware type the load procedure of a program compares, in hex without blanks as the device
	 * stub shows a device's (<code>00000000030D</code>, so that a value copied from a stub is found in
	 * the catalog): the bytes of {@link #comparedHardwareType(Program)} without the
	 * zeros the inline data carries beyond the {@value #HARDWARE_TYPE_LENGTH} bytes of the property;
	 * <code>null</code> if the program compares none.
	 */
	public static String hardwareTypeText(Program program) {
		byte[] compared = comparedHardwareType(program);
		if (compared == null || compared.length == 0) {
			return null;
		}
		int length = compared.length;
		if (length > HARDWARE_TYPE_LENGTH && zeros(compared, HARDWARE_TYPE_LENGTH)) {
			length = HARDWARE_TYPE_LENGTH;
		}
		return HexFormat.of().withUpperCase().formatHex(Arrays.copyOf(compared, length));
	}

	private static boolean zeros(byte[] data, int start) {
		for (int n = start; n < data.length; n++) {
			if (data[n] != 0) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Whether two values are equal when the shorter is padded with zeros (as the download compares a
	 * property with the inline data of a <code>CompareProp</code> step).
	 */
	public static boolean samePadded(byte[] a, byte[] b) {
		for (int n = 0; n < Math.max(a.length, b.length); n++) {
			if ((n < a.length ? a[n] : 0) != (n < b.length ? b[n] : 0)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * The given texts as one, separated by semicolons.
	 */
	private static ResKey join(List<ResKey> parts) {
		ResKey result = parts.get(0);
		for (int n = 1; n < parts.size(); n++) {
			result = I18NConstants.JOIN__FIRST_NEXT.fill(result, parts.get(n));
		}
		return result;
	}

	private static String normalize(String orderNumber) {
		return orderNumber.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
	}

}
