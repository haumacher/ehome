/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.programming;

import java.util.regex.PatternSyntaxException;

import com.top_logic.basic.util.ResKey;

import de.haumacher.ehome.knx.EtsRegex;
import de.haumacher.ehome.knx.ParameterValues;
import de.haumacher.ehome.model.operational.FloatingPointType;
import de.haumacher.ehome.model.operational.NumericType;
import de.haumacher.ehome.model.operational.ParameterType;
import de.haumacher.ehome.model.operational.ProgramMessage;
import de.haumacher.ehome.model.operational.TextType;
import de.haumacher.ehome.model.operational.TimeType;

/**
 * Whether a value fits the restriction its parameter type defines (haumacher/ehome #235): the range of a
 * number or time, the pattern of a text (as ETS reads it, {@link EtsRegex}).
 *
 * <p>
 * A value violating it is refused with the type's message of the program
 * ({@link ParameterType#getValidationMessage()}, ETS: <code>ValidationErrorRef</code>), in the reader's
 * language; without one with E-Home's reason. The editor of a device refuses such an input
 * ({@link DeviceSettings#typed(ParameterType, Object)}), a download a stored value
 * ({@link DeviceConfiguration#storedValueViolation(de.haumacher.ehome.model.operational.ParameterView)}).
 * </p>
 */
public final class ParameterTypeCheck {

	private ParameterTypeCheck() {
		// Static helpers.
	}

	/**
	 * Why the given value does not fit the restriction of the given type, <code>null</code> if it does.
	 *
	 * @param value
	 *        A typed value (see {@link DeviceSettings#typed(ParameterType, Object)}): a whole number for an
	 *        integer or time type, a number for a floating point type, a text for a text type
	 *        (<code>null</code> as the empty text); a value of another type is not checked here.
	 */
	public static ResKey violation(ParameterType type, Object value) {
		if (type instanceof TextType text) {
			return textViolation(text, value == null ? "" : value.toString());
		}
		if (!(value instanceof Number number)) {
			return null;
		}
		if (type instanceof NumericType || type instanceof TimeType) {
			long given = number.longValue();
			long min = type instanceof NumericType numeric ? numeric.getMin() : ((TimeType) type).getMin();
			long max = type instanceof NumericType numeric ? numeric.getMax() : ((TimeType) type).getMax();
			if (given < min || given > max) {
				return message(type, I18NConstants.ERROR_OUT_OF_RANGE__VALUE_MIN_MAX.fill(given, min, max));
			}
		} else if (type instanceof FloatingPointType floating) {
			double given = number.doubleValue();
			if (Double.isNaN(given) || given < floating.getMin() || given > floating.getMax()) {
				return message(type, I18NConstants.ERROR_OUT_OF_RANGE__VALUE_MIN_MAX.fill(
					ParameterValues.encodeDecimal(given), ParameterValues.encodeDecimal(floating.getMin()),
					ParameterValues.encodeDecimal(floating.getMax())));
			}
		}
		return null;
	}

	private static ResKey textViolation(TextType type, String text) {
		String pattern = type.getPattern();
		try {
			if (EtsRegex.matches(pattern, text)) {
				return null;
			}
		} catch (PatternSyntaxException ex) {
			// The manufacturer's restriction cannot be checked: no value is taken unchecked.
			return I18NConstants.ERROR_PATTERN_INVALID__PATTERN_DETAIL.fill(pattern, ex.getDescription());
		}
		return message(type, I18NConstants.ERROR_TEXT_MISMATCH__TEXT_PATTERN.fill(text, pattern));
	}

	/**
	 * The message of the program for a value violating the given type, the given reason of E-Home if the
	 * type has none.
	 */
	private static ResKey message(ParameterType type, ResKey reason) {
		ProgramMessage message = type.getValidationMessage();
		ResKey text = message == null ? null : message.getText();
		return text != null ? text : reason;
	}

}
