/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.programming;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;

import de.haumacher.ehome.model.operational.LoadCase;
import de.haumacher.ehome.model.operational.LoadStep;
import de.haumacher.ehome.model.operational.LoadStepKind;
import de.haumacher.ehome.model.operational.ParameterView;

/**
 * The steps of a load procedure (<code>ehome.operational:LoadProcedure</code>) with switches among them
 * (ETS 5 and 6: <code>choose</code>/<code>when</code> in a <code>LoadProcedure</code>, haumacher/ehome
 * #230).
 *
 * <p>
 * A switch is a step of the kind <code>Switch</code> with the parameter placement deciding it
 * ({@link LoadStep#getInput()}) and its cases ({@link LoadStep#getCases()}), each holding steps, nested
 * switches too. For a device, the switch stands for the steps of its cases in effect, in their order,
 * at the place of the switch ({@link #effective(List, Supplier)}). The cases in effect are chosen as the
 * cases of a switch of the program's structure are in the parameter dialog
 * ({@link DeviceConfiguration#casesFor(List, java.util.function.Function, java.util.function.Predicate, String)}):
 * with the effective value of the input for the device ({@link DeviceConfiguration#value(ParameterView)}:
 * its setting, else the default, or the value an assignment in effect gives it, whether or not the
 * placement is shown), every case whose pattern matches, else the default case.
 * </p>
 *
 * <p>
 * A reading that has no device (the hardware type a program compares, the checksum of the address
 * table's segment) takes every step in the order of the document, the switches left out and the
 * conditions of their cases ignored ({@link #all(List)}).
 * </p>
 */
public final class LoadProcedures {

	private LoadProcedures() {
		// Static helpers.
	}

	/**
	 * Whether the given step is a switch among the steps.
	 */
	public static boolean isSwitch(LoadStep step) {
		TLClassifier kind = step.getKind();
		return kind != null && LoadStepKind.SWITCH_CLASSIFIER.equals(kind.getName());
	}

	/**
	 * The steps the given ones stand for in a download into the given device
	 * (<code>ehome.physical:Device</code>), see {@link #effective(List, Supplier)}.
	 */
	public static List<LoadStep> effective(List<? extends LoadStep> steps, TLObject device) {
		return effective(steps, new Supplier<>() {
			private DeviceConfiguration _configuration;

			@Override
			public DeviceConfiguration get() {
				if (_configuration == null) {
					_configuration = new DeviceConfiguration(device);
				}
				return _configuration;
			}
		});
	}

	/**
	 * The steps the given ones stand for in a download into the device of the given configuration: each
	 * switch replaced by the steps of its cases in effect, in their order, nested switches resolved.
	 *
	 * @param configuration
	 *        The configuration of the device, asked only if there is a switch.
	 */
	public static List<LoadStep> effective(List<? extends LoadStep> steps, Supplier<DeviceConfiguration> configuration) {
		List<LoadStep> result = new ArrayList<>(steps.size());
		addEffective(result, steps, configuration);
		return result;
	}

	private static void addEffective(List<LoadStep> result, List<? extends LoadStep> steps,
			Supplier<DeviceConfiguration> configuration) {
		for (LoadStep step : steps) {
			if (isSwitch(step)) {
				for (LoadCase selected : casesInEffect(step, configuration.get())) {
					addEffective(result, selected.getSteps(), configuration);
				}
			} else {
				result.add(step);
			}
		}
	}

	/**
	 * The cases of the given switch in effect for the device of the given configuration, in their order.
	 */
	public static List<LoadCase> casesInEffect(LoadStep choice, DeviceConfiguration configuration) {
		ParameterView input = choice.getInput();
		String value = input == null ? null : configuration.value(input);
		return DeviceConfiguration.casesFor(choice.getCases(), LoadCase::getPattern, LoadCase::getIsDefault, value);
	}

	/**
	 * Every step of the given ones and of the cases of their switches, in the order of the document,
	 * without the switches themselves, whatever the conditions of the cases.
	 */
	public static List<LoadStep> all(List<? extends LoadStep> steps) {
		List<LoadStep> result = new ArrayList<>(steps.size());
		addAll(result, steps);
		return result;
	}

	private static void addAll(List<LoadStep> result, List<? extends LoadStep> steps) {
		for (LoadStep step : steps) {
			if (isSwitch(step)) {
				for (LoadCase alternative : step.getCases()) {
					addAll(result, alternative.getSteps());
				}
			} else {
				result.add(step);
			}
		}
	}

}
