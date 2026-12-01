/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.programming.download;

import com.top_logic.basic.util.ResKey;

/**
 * How a comparison step of a load procedure judges the value a device answers (ETS:
 * <code>LdCtrlCompareProp</code>, <code>LdCtrlCompareMem</code>, <code>LdCtrlCompareRelMem</code> with their
 * attributes <code>InlineData</code>, <code>Mask</code> and <code>Invert</code>, haumacher/ehome #234).
 *
 * <p>
 * The mask is applied by a bitwise AND to the value and to the expected bytes alike, byte by byte from the first
 * byte on; a byte beyond the mask is compared whole (the product files give the mask as long as the data). The
 * values are equal when the masked bytes are. A comparison succeeds when they are equal, an inverted one when they
 * differ: the MDT programs compare a byte of memory with <code>InlineData="FF" Mask="FF" Invert="true"</code>, "the
 * memory must not hold FF" (a device without a valid content there).
 * </p>
 *
 * @param expected
 *        The expected bytes (the step's data).
 * @param mask
 *        The bits compared, <code>null</code> for every bit.
 * @param inverted
 *        Whether the comparison succeeds when the values differ.
 */
public record Comparison(byte[] expected, byte[] mask, boolean inverted) {

	/**
	 * Whether every bit is compared and the comparison succeeds on equal values.
	 */
	public boolean isPlain() {
		return mask == null && !inverted;
	}

	/**
	 * Whether the comparison of the given value read from the device succeeds.
	 *
	 * @param value
	 *        The value read.
	 * @param prefix
	 *        Whether the value and the expected bytes are compared as far as both reach, the rest of the longer
	 *        being zero (a property, whose length the device decides); otherwise a value of another length differs.
	 */
	public boolean succeeds(byte[] value, boolean prefix) {
		return equal(value, prefix) != inverted;
	}

	private boolean equal(byte[] value, boolean prefix) {
		if (!prefix && value.length != expected.length) {
			return false;
		}
		for (int n = 0; n < Math.max(value.length, expected.length); n++) {
			int actual = n < value.length ? value[n] & 0xFF : 0;
			int wanted = n < expected.length ? expected[n] & 0xFF : 0;
			if (mask != null && n < mask.length) {
				actual &= mask[n] & 0xFF;
				wanted &= mask[n] & 0xFF;
			}
			if (actual != wanted) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Describes the comparison of a property, for a person.
	 */
	public ResKey describeProperty(int objectIndex, int propertyId) {
		String value = Operation.hex(expected);
		if (inverted) {
			return mask == null
				? I18NConstants.OP_COMPARE_PROPERTY_NOT__OBJECT_PROPERTY_VALUE.fill(objectIndex, propertyId, value)
				: I18NConstants.OP_COMPARE_PROPERTY_NOT_MASKED__OBJECT_PROPERTY_VALUE_MASK.fill(objectIndex, propertyId,
					value, Operation.hex(mask));
		}
		return mask == null
			? I18NConstants.OP_COMPARE_PROPERTY__OBJECT_PROPERTY_VALUE.fill(objectIndex, propertyId, value)
			: I18NConstants.OP_COMPARE_PROPERTY_MASKED__OBJECT_PROPERTY_VALUE_MASK.fill(objectIndex, propertyId, value,
				Operation.hex(mask));
	}

	/**
	 * Describes the comparison of memory from the given address on, for a person.
	 */
	public ResKey describeMemory(int address) {
		String from = String.format("%04X", address);
		String to = String.format("%04X", address + expected.length - 1);
		String value = Operation.hex(expected);
		if (inverted) {
			return mask == null
				? I18NConstants.OP_COMPARE_MEMORY_NOT__FROM_TO_VALUE.fill(from, to, value)
				: I18NConstants.OP_COMPARE_MEMORY_NOT_MASKED__FROM_TO_VALUE_MASK.fill(from, to, value,
					Operation.hex(mask));
		}
		return mask == null
			? I18NConstants.OP_COMPARE_MEMORY__FROM_TO_VALUE.fill(from, to, value)
			: I18NConstants.OP_COMPARE_MEMORY_MASKED__FROM_TO_VALUE_MASK.fill(from, to, value, Operation.hex(mask));
	}

	/**
	 * Why the comparison of a property failed with the given value read, for a person: the value read, the
	 * expected one, the mask and whether a value other than the expected one was required.
	 */
	public ResKey propertyMismatch(int objectIndex, int propertyId, byte[] value) {
		String read = Operation.hex(value);
		String wanted = Operation.hex(expected);
		if (inverted) {
			return mask == null
				? I18NConstants.EXEC_PROPERTY_NOT__OBJECT_PROPERTY_VALUE_EXCLUDED.fill(objectIndex, propertyId, read,
					wanted)
				: I18NConstants.EXEC_PROPERTY_NOT_MASKED__OBJECT_PROPERTY_VALUE_EXCLUDED_MASK.fill(objectIndex,
					propertyId, read, wanted, Operation.hex(mask));
		}
		return mask == null
			? I18NConstants.EXEC_PROPERTY__OBJECT_PROPERTY_VALUE_EXPECTED.fill(objectIndex, propertyId, read, wanted)
			: I18NConstants.EXEC_PROPERTY_MASKED__OBJECT_PROPERTY_VALUE_EXPECTED_MASK.fill(objectIndex, propertyId,
				read, wanted, Operation.hex(mask));
	}

	/**
	 * Why the comparison of memory at the given address failed with the given bytes read, for a person: the bytes
	 * read, the expected ones, the mask and whether a value other than the expected one was required.
	 */
	public ResKey memoryMismatch(int address, byte[] value) {
		String at = String.format("%04X", address);
		String read = Operation.hex(value);
		String wanted = Operation.hex(expected);
		if (inverted) {
			return mask == null
				? I18NConstants.EXEC_MEMORY_NOT__ADDRESS_READ_EXCLUDED.fill(at, read, wanted)
				: I18NConstants.EXEC_MEMORY_NOT_MASKED__ADDRESS_READ_EXCLUDED_MASK.fill(at, read, wanted,
					Operation.hex(mask));
		}
		return mask == null
			? I18NConstants.EXEC_MEMORY__ADDRESS_READ_EXPECTED.fill(at, read, wanted)
			: I18NConstants.EXEC_MEMORY_MASKED__ADDRESS_READ_EXPECTED_MASK.fill(at, read, wanted, Operation.hex(mask));
	}

}
