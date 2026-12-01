/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.programming.download;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;
import com.top_logic.basic.util.ResKey3;
import com.top_logic.basic.util.ResKey4;
import com.top_logic.basic.util.ResKey5;
import com.top_logic.basic.util.ResKeyN;
import com.top_logic.layout.I18NConstantsBase;

/**
 * Internationalization constants for this package.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en The device has no program.
	 */
	public static ResKey ERROR_NO_PROGRAM;

	/**
	 * @en The device has no complete individual address (area, line, device).
	 */
	public static ResKey ERROR_NO_ADDRESS;

	/**
	 * @en The download image is incomplete: {0}
	 */
	public static ResKey1 ERROR_IMAGE__PROBLEM;

	/**
	 * @en The program uses dynamic modules (ETS 5.6 and later) with a construct the import could not interpret, or was imported without them: parts of its modules are missing.
	 */
	public static ResKey ERROR_PROGRAM_USES_MODULES;

	/**
	 * @en The device holds another layout of its dynamic modules than E-Home computes ({0}); a download with E-Home''s layout would scramble its configuration. Use "Download with E-Home''s module layout" to replace the device''s layout.
	 */
	public static ResKey1 ERROR_MODULE_LAYOUT_DIFFERS__DIFFERENCES;

	/**
	 * @en No difference between the layout of the device's dynamic modules and E-Home's is recorded.
	 */
	public static ResKey ERROR_NO_LAYOUT_DIFFERENCE;

	/**
	 * @en Download "{0}" ({1}) through {2} with E-Home''s layout of its dynamic modules? The device holds another layout (argument values: {3}); the download replaces it, so that the device''s configuration is E-Home''s.
	 */
	public static ResKey4 CONFIRM_LAYOUT__DEVICE_ADDRESS_GATEWAY_DIFFERENCES;

	/**
	 * @en The program has no mask version; its load procedure is not known.
	 */
	public static ResKey ERROR_NO_MASK;

	/**
	 * @en The medium {0} of mask {1} is not supported; supported is twisted pair (TP).
	 */
	public static ResKey2 ERROR_UNSUPPORTED_MEDIUM__MEDIUM_MASK;

	/**
	 * @en Neither the program nor its mask {0} has a load procedure for a full download.
	 */
	public static ResKey1 ERROR_NO_PROCEDURE__MASK;

	/**
	 * @en Step {0}: the step kind {1} is not supported (mask {2}).
	 */
	public static ResKey3 ERROR_UNSUPPORTED_STEP__STEP_KIND_MASK;

	/**
	 * @en Step {0}: mask {1} names no load control for load state machine {2}: neither through properties (feature PropertyMappedLsms) nor in memory (resources of the flavour LoadControl_M112).
	 */
	public static ResKey3 ERROR_NO_LOAD_CONTROL__STEP_MASK_LSM;

	/**
	 * @en Step {0}: the load state machine is given by object type, not by index; not supported.
	 */
	public static ResKey1 ERROR_LSM_BY_TYPE__STEP;

	/**
	 * @en Step {0}: mask {1} has no interface object for load state machine {2}.
	 */
	public static ResKey3 ERROR_NO_LSM_OBJECT__STEP_MASK_LSM;

	/**
	 * @en Step {0}: the segment type {1} is not supported; supported are the absolute segments (types 0 and 1).
	 */
	public static ResKey2 ERROR_SEGMENT_TYPE__STEP_TYPE;

	/**
	 * @en Step {0}: the memory space {1} is not supported; only the standard memory is written.
	 */
	public static ResKey2 ERROR_MEMORY_SPACE__STEP_SPACE;

	/**
	 * @en Step {0}: the step has no data to compare with.
	 */
	public static ResKey1 ERROR_NO_INLINE_DATA__STEP;

	/**
	 * @en Step {0}: the step''s data has {1} bytes, the step names {2}.
	 */
	public static ResKey3 ERROR_DATA_SIZE__STEP_DATA_SIZE;

	/**
	 * @en Step {0}: the control variable {1} is not supported.
	 */
	public static ResKey2 ERROR_CONTROL_VARIABLE__STEP_VARIABLE;

	/**
	 * @en Step {0}: object {1} property {2} holds no image E-Home knows (supported: the download stamps of mask resources of the flavour Stamp_SystemB, and the table references of resources of the flavours Ptr_*).
	 */
	public static ResKey3 ERROR_UNKNOWN_IMAGE__STEP_OBJECT_PROPERTY;

	/**
	 * @en Step {0}: {1} stamps are to be written, the load state machine has {2} stamped segments.
	 */
	public static ResKey3 ERROR_STAMP_COUNT__STEP_COUNT_SEGMENTS;

	/**
	 * @en Step {0}: the mask {1} controls its load state machines in memory, a relative segment needs them as properties.
	 */
	public static ResKey2 ERROR_RELATIVE_IN_MEMORY__STEP_MASK;

	/**
	 * @en Step {0}: the relative memory of object {1} is not known: the procedure allocates no relative segment there, and the mask {2} places nothing in it.
	 */
	public static ResKey3 ERROR_NO_RELATIVE_SEGMENT__STEP_OBJECT_MASK;

	/**
	 * @en {0} lies in the relative segment of load state machine {1}, which the load procedure does not write.
	 */
	public static ResKey2 ERROR_RELATIVE_NOT_WRITTEN__BLOCK_LSM;

	/**
	 * @en Step {0}: the segment {1} of the association table (dynamic table management) does not hold the table of {2} bytes.
	 */
	public static ResKey3 ERROR_ASSOCIATION_SPACE__STEP_SEGMENT_LENGTH;

	/**
	 * @en The byte at {0} is written only in some of its bits (mask {1}); writing parts of a byte is not supported.
	 */
	public static ResKey2 ERROR_PARTIAL_MASK__ADDRESS_MASK;

	/**
	 * @en The memory {0} ({1}) is not written by the load procedure: it lies in no segment the procedure allocates and is no memory it writes.
	 */
	public static ResKey2 ERROR_NOT_WRITTEN__ADDRESS_BLOCK;

	/**
	 * @en Step {0}: the memory {1}, whose image the step takes, is not written from the image by a later step.
	 */
	public static ResKey2 ERROR_IMAGE_NOT_WRITTEN__STEP_RANGE;

	/**
	 * @en Step {0}: the merge point {1} is left in the procedure.
	 */
	public static ResKey2 ERROR_MERGE__STEP_ID;

	/**
	 * @en Writing to the KNX bus is switched off in this installation. The configuration variable tl_ehome_programming_write_enabled=true allows downloads.
	 */
	public static ResKey ERROR_WRITE_DISABLED;

	/**
	 * @en The KNX gateway "{0}" is no address (address or address:port).
	 */
	public static ResKey1 ERROR_BAD_GATEWAY__VALUE;

	/**
	 * @en The project has neither a KNX gateway nor a controller to reach the bus through: choose one with "Choose the gateway".
	 */
	public static ResKey ERROR_NO_BUS_PATH;

	/**
	 * @en The connection through {0} failed: {1}
	 */
	public static ResKey2 ERROR_CONNECTION__PATH_DETAIL;

	/**
	 * @en Download into {0} through {1}: {2} operations done in {3,number,0.0} s.
	 */
	public static ResKey4 DOWNLOAD_DONE__DEVICE_GATEWAY_COUNT_SECONDS;

	/**
	 * @en Download into {0} through {1} failed at operation {2}: {3}
	 */
	public static ResKey4 DOWNLOAD_FAILED__DEVICE_GATEWAY_NUMBER_REASON;

	/**
	 * @en Comparison of {0} through {1}: the device equals the download image in {2} of {3} blocks.
	 */
	public static ResKey4 COMPARE_DONE__DEVICE_GATEWAY_EQUAL_BLOCKS;

	/**
	 * @en Comparison of {0} through {1} aborted: the device equals the download image in {2} of the {3} blocks compared up to then.
	 */
	public static ResKey4 COMPARE_ABORTED__DEVICE_GATEWAY_EQUAL_BLOCKS;

	/**
	 * @en Aborted at {0}: the {1} bytes compared before are identical.
	 */
	public static ResKey2 REPORT_BLOCK_ABORTED_EQUAL__ADDRESS_COUNT;

	/**
	 * @en Aborted at {0}: {1} of the {2} bytes compared before differ: {3}
	 */
	public static ResKey4 REPORT_BLOCK_ABORTED_DIFFERENT__ADDRESS_DIFFERENT_COUNT_RANGES;

	/**
	 * @en Comparison of {0} through {1} failed: {2}
	 */
	public static ResKey3 COMPARE_FAILED__DEVICE_GATEWAY_REASON;

	/**
	 * @en {0} ({1})
	 */
	public static ResKey2 EXEC_PROGRAM_MESSAGE__MESSAGE_DETAIL;

	/**
	 * @en Failure
	 */
	public static ResKey LEVEL_FAILURE;

	/**
	 * @en Note
	 */
	public static ResKey LEVEL_NOTE;

	/**
	 * @en Identical
	 */
	public static ResKey LEVEL_IDENTICAL;

	/**
	 * @en Different
	 */
	public static ResKey LEVEL_DIFFERENT;

	/**
	 * @en Download into {0} ({1}) through {2}? {3} The device''s application is unloaded and loaded anew; the device does not work until the download is complete.
	 */
	public static ResKey4 CONFIRM_DOWNLOAD__DEVICE_ADDRESS_PATH_CHANGES;

	/**
	 * @en Changes since the last download: {0}.
	 */
	public static ResKey1 CHANGES_SINCE_DOWNLOAD__COUNT;

	/**
	 * @en No earlier download of the device is known.
	 */
	public static ResKey CHANGES_NO_DOWNLOAD;

	/**
	 * @en Write the individual address {0} into the device in programming mode, through {1}? Press the programming button of exactly one device first.
	 */
	public static ResKey2 CONFIRM_ADDRESS__ADDRESS_PATH;

	/**
	 * @en Connecting to {0}
	 */
	public static ResKey1 PROGRESS_CONNECTING__GATEWAY;

	/**
	 * @en Operation {0} of {1}: {2}
	 */
	public static ResKey3 PROGRESS_OPERATION__NUMBER_COUNT_TEXT;

	/**
	 * @en Reading {0}
	 */
	public static ResKey1 PROGRESS_READING__WHAT;

	/**
	 * @en {0}: {1} of {2}
	 */
	public static ResKey3 PROGRESS_READING_AT__BLOCK_ADDRESS_RANGE;

	/**
	 * @en The download is refused: {0}
	 */
	public static ResKey1 ERROR_REFUSED__PROBLEMS;

	/**
	 * @en {0} operations, {1} bytes to write; {2}.
	 */
	public static ResKey3 PLAN_SUMMARY__COUNT_BYTES_PROCEDURE;

	/**
	 * @en Not loaded (as ETS does not load it): {0}
	 */
	public static ResKey1 NOTE_NOT_LOADED__BLOCK;

	/**
	 * @en the load procedure of the program (ProductProcedure)
	 */
	public static ResKey PROCEDURE_PRODUCT;

	/**
	 * @en the {0} procedure of mask {1} (DefaultProcedure)
	 */
	public static ResKey2 PROCEDURE_DEFAULT__SCOPE_MASK;

	/**
	 * @en the {0} procedure of mask {1} merged with the program''s (MergedProcedure)
	 */
	public static ResKey2 PROCEDURE_MERGED__SCOPE_MASK;

	/**
	 * @en Programming of {0}
	 */
	public static ResKey1 COMMIT_PROGRAMMED__DEVICE;

	/**
	 * @en Individual address of {0} programmed
	 */
	public static ResKey1 COMMIT_ADDRESS_PROGRAMMED__DEVICE;

	/**
	 * @en Programming of {0} with E-Home''s module layout
	 */
	public static ResKey1 COMMIT_LAYOUT_PROGRAMMED__DEVICE;

	/**
	 * @en Reading the device descriptor of {0} through {1} failed: {2}
	 */
	public static ResKey3 ACCESS_DESCRIPTOR_FAILED__DEVICE_PATH_REASON;

	/**
	 * @en Reading object {0} property {1} of {2} through {3} failed: {4}
	 */
	public static ResKey5 ACCESS_READ_PROPERTY_FAILED__OBJECT_PROPERTY_DEVICE_PATH_REASON;

	/**
	 * @en Reading object {0} property {1} of {2} through {3} failed: the device refuses the access (failed/forbidden).
	 */
	public static ResKey4 ACCESS_READ_PROPERTY_REFUSED__OBJECT_PROPERTY_DEVICE_PATH;

	/**
	 * @en Reading memory {0} ({1} bytes) of {2} through {3} failed: {4}
	 */
	public static ResKey5 ACCESS_READ_MEMORY_FAILED__ADDRESS_LENGTH_DEVICE_PATH_REASON;

	/**
	 * @en Reading memory {0} ({1} bytes) of {2} through {3} failed: the device answered with {4} bytes.
	 */
	public static ResKey5 ACCESS_READ_MEMORY_SHORT__ADDRESS_LENGTH_DEVICE_PATH_COUNT;

	/**
	 * @en Interrupted.
	 */
	public static ResKey ACCESS_INTERRUPTED;

	/**
	 * @en The load control "{0}" of object {1} of {2} through {3} failed: {4}
	 */
	public static ResKey5 ACCESS_LOAD_CONTROL_FAILED__CONTROL_OBJECT_DEVICE_PATH_REASON;

	/**
	 * @en The load control "{0}" of object {1} of {2} through {3} failed: the device refused the load control.
	 */
	public static ResKey4 ACCESS_LOAD_CONTROL_REFUSED__CONTROL_OBJECT_DEVICE_PATH;

	/**
	 * @en Writing object {0} property {1} of {2} through {3} failed: {4}
	 */
	public static ResKey5 ACCESS_WRITE_PROPERTY_FAILED__OBJECT_PROPERTY_DEVICE_PATH_REASON;

	/**
	 * @en Writing object {0} property {1} of {2} through {3} failed: the device refuses the access (failed/forbidden).
	 */
	public static ResKey4 ACCESS_WRITE_PROPERTY_REFUSED__OBJECT_PROPERTY_DEVICE_PATH;

	/**
	 * @en Writing object {0} property {1} of {2} through {3} failed: the device answered with {4}, written was {5}.
	 */
	public static ResKeyN ACCESS_WRITE_PROPERTY_ANSWER__OBJECT_PROPERTY_DEVICE_PATH_VALUE_WRITTEN;

	/**
	 * @en Writing memory {0} ({1} bytes) of {2} through {3} failed: {4}
	 */
	public static ResKey5 ACCESS_WRITE_MEMORY_FAILED__ADDRESS_LENGTH_DEVICE_PATH_REASON;

	/**
	 * @en The restart of {0} through {1} failed: {2}
	 */
	public static ResKey3 ACCESS_RESTART_FAILED__DEVICE_PATH_REASON;

	/**
	 * @en The authorization at {0} through {1} failed: {2}
	 */
	public static ResKey3 ACCESS_AUTHORIZE_FAILED__DEVICE_PATH_REASON;

	/**
	 * @en A device with the address {0} exists, but is not in programming mode.
	 */
	public static ResKey1 ACCESS_ADDRESS_NOT_IN_PROGRAMMING_MODE__ADDRESS;

	/**
	 * @en Writing the individual address {0} through {1} failed: {2}
	 */
	public static ResKey3 ACCESS_WRITE_ADDRESS_FAILED__ADDRESS_PATH_REASON;

	/**
	 * @en No connection to the gateway {0}: {1}
	 */
	public static ResKey2 ACCESS_NO_GATEWAY__ADDRESS_REASON;

	/**
	 * @en Interrupted while connecting to {0}.
	 */
	public static ResKey1 ACCESS_CONNECT_INTERRUPTED__ADDRESS;

	/**
	 * @en Start loading
	 */
	public static ResKey CONTROL_LOAD;

	/**
	 * @en Load completed
	 */
	public static ResKey CONTROL_LOAD_COMPLETED;

	/**
	 * @en Unload
	 */
	public static ResKey CONTROL_UNLOAD;

	/**
	 * @en Allocate absolute segment {0}-{1} ({2} bytes, access {3}, memory type {4}, flags {5})
	 */
	public static ResKeyN CONTROL_ALLOCATE_ABSOLUTE__FROM_TO_LENGTH_ACCESS_TYPE_FLAGS;

	/**
	 * @en Allocate stack segment {0}-{1} ({2} bytes, access {3}, memory type {4}, flags {5})
	 */
	public static ResKeyN CONTROL_ALLOCATE_STACK__FROM_TO_LENGTH_ACCESS_TYPE_FLAGS;

	/**
	 * @en Allocate a relative segment of {0} bytes, the device keeping its memory
	 */
	public static ResKey1 CONTROL_ALLOCATE_RELATIVE__LENGTH;

	/**
	 * @en Allocate a relative segment of {0} bytes filled with {1}
	 */
	public static ResKey2 CONTROL_ALLOCATE_RELATIVE_FILLED__LENGTH_FILL;

	/**
	 * @en Task segment {0}, PEI type {1}, application {2}
	 */
	public static ResKey3 CONTROL_TASK_SEGMENT__ADDRESS_PEI_APPLICATION;

	/**
	 * @en Task control 1, event handler {0}, {1} objects
	 */
	public static ResKey2 CONTROL_TASK_CONTROL__HANDLER_OBJECTS;

	/**
	 * @en Task pointer, initialisation {0}, save {1}, serial interface {2}
	 */
	public static ResKey3 CONTROL_TASK_POINTER__INIT_SAVE_SERIAL;

	/**
	 * @en Task control 2, callback {0}, object table {1}, segment 0 at {2}, segment 1 at {3}
	 */
	public static ResKey4 CONTROL_TASK_CONTROL_2__CALLBACK_TABLE_SEGMENT0_SEGMENT1;

	/**
	 * @en Additional load control {0}
	 */
	public static ResKey1 CONTROL_ADDITIONAL__TYPE;

	/**
	 * @en Load event {0}
	 */
	public static ResKey1 CONTROL_EVENT__EVENT;

	/**
	 * @en Unloaded
	 */
	public static ResKey LOAD_STATE_UNLOADED;

	/**
	 * @en Loaded
	 */
	public static ResKey LOAD_STATE_LOADED;

	/**
	 * @en Loading
	 */
	public static ResKey LOAD_STATE_LOADING;

	/**
	 * @en Error
	 */
	public static ResKey LOAD_STATE_ERROR;

	/**
	 * @en Unloading
	 */
	public static ResKey LOAD_STATE_UNLOADING;

	/**
	 * @en Load completing
	 */
	public static ResKey LOAD_STATE_LOAD_COMPLETING;

	/**
	 * @en State {0}
	 */
	public static ResKey1 LOAD_STATE_OTHER__NUMBER;

	/**
	 * @en Connect
	 */
	public static ResKey OP_CONNECT;

	/**
	 * @en Disconnect
	 */
	public static ResKey OP_DISCONNECT;

	/**
	 * @en Check that the device has the mask version {0}
	 */
	public static ResKey1 OP_CHECK_MASK__MASK;

	/**
	 * @en Check that the device has one of the mask versions {0}
	 */
	public static ResKey1 OP_CHECK_MASKS__MASKS;

	/**
	 * @en Compare object {0} property {1} with {2}
	 */
	public static ResKey3 OP_COMPARE_PROPERTY__OBJECT_PROPERTY_VALUE;

	/**
	 * @en Compare object {0} property {1} with {2} under the mask {3}
	 */
	public static ResKey4 OP_COMPARE_PROPERTY_MASKED__OBJECT_PROPERTY_VALUE_MASK;

	/**
	 * @en Check that object {0} property {1} differs from {2}
	 */
	public static ResKey3 OP_COMPARE_PROPERTY_NOT__OBJECT_PROPERTY_VALUE;

	/**
	 * @en Check that object {0} property {1} differs from {2} under the mask {3}
	 */
	public static ResKey4 OP_COMPARE_PROPERTY_NOT_MASKED__OBJECT_PROPERTY_VALUE_MASK;

	/**
	 * @en Load control of load state machine {0} (object {1}): {2} [{3}]; expected load state: {4}
	 */
	public static ResKey5 OP_LOAD_CONTROL__LSM_OBJECT_CONTROL_BYTES_STATE;

	/**
	 * @en Load control of load state machine {0} into memory {1}: {2} [{3}]; expected load state at {4}: {5}
	 */
	public static ResKeyN OP_MEMORY_LOAD_CONTROL__LSM_ADDRESS_CONTROL_BYTES_STATUS_STATE;

	/**
	 * @en Write memory {0}-{1} ({2} bytes, {3}): {4}
	 */
	public static ResKey5 OP_WRITE_MEMORY__FROM_TO_LENGTH_WHAT_DATA;

	/**
	 * @en Write memory {0}-{1} ({2} bytes, {3}), verified: {4}
	 */
	public static ResKey5 OP_WRITE_MEMORY_VERIFIED__FROM_TO_LENGTH_WHAT_DATA;

	/**
	 * @en Compare memory {0}-{1} with {2}
	 */
	public static ResKey3 OP_COMPARE_MEMORY__FROM_TO_VALUE;

	/**
	 * @en Read where the device placed the segment of load state machine {0} (property 7 of object {0})
	 */
	public static ResKey1 OP_READ_SEGMENT_START__LSM;

	/**
	 * @en In the relative segment of load state machine {0}, from its start: {1}
	 */
	public static ResKey2 OP_RELATIVE__LSM_OPERATION;

	/**
	 * @en Read object {0} property {1} to compare it later
	 */
	public static ResKey2 OP_REMEMBER_PROPERTY__OBJECT_PROPERTY;

	/**
	 * @en Check that object {0} property {1} still holds the value read before
	 */
	public static ResKey2 OP_COMPARE_REMEMBERED_PROPERTY__OBJECT_PROPERTY;

	/**
	 * @en Compare memory {0}-{1} with {2} under the mask {3}
	 */
	public static ResKey4 OP_COMPARE_MEMORY_MASKED__FROM_TO_VALUE_MASK;

	/**
	 * @en Check that memory {0}-{1} differs from {2}
	 */
	public static ResKey3 OP_COMPARE_MEMORY_NOT__FROM_TO_VALUE;

	/**
	 * @en Check that memory {0}-{1} differs from {2} under the mask {3}
	 */
	public static ResKey4 OP_COMPARE_MEMORY_NOT_MASKED__FROM_TO_VALUE_MASK;

	/**
	 * @en Write object {0} property {1} element {2} ({3}): {4}
	 */
	public static ResKey5 OP_WRITE_PROPERTY__OBJECT_PROPERTY_ELEMENTS_WHAT_DATA;

	/**
	 * @en Restart the device
	 */
	public static ResKey OP_RESTART;

	/**
	 * @en Authorize with the key {0}
	 */
	public static ResKey1 OP_AUTHORIZE__KEY;

	/**
	 * @en Wait {0} ms
	 */
	public static ResKey1 OP_DELAY__MILLISECONDS;

	/**
	 * @en Not executed: {0}
	 */
	public static ResKey1 OP_SKIP__REASON;

	/**
	 * @en Write the individual address {0} into the device in programming mode
	 */
	public static ResKey1 OP_WRITE_ADDRESS__ADDRESS;

	/**
	 * @en A progress text of ETS, nothing is sent to the device.
	 */
	public static ResKey SKIP_PROGRESS_TEXT;

	/**
	 * @en Takes the image of the memory {0} for ETS; nothing is sent to the device, a later step writes the bytes of the image there.
	 */
	public static ResKey1 SKIP_IMAGE_MEMORY__RANGE;

	/**
	 * @en Takes the image of the memory {0} ({1}) for ETS; nothing is sent to the device, a later step writes the bytes of the image there.
	 */
	public static ResKey2 SKIP_IMAGE_MEMORY_RESOURCES__RANGE_RESOURCES;

	/**
	 * @en The parameter value {0} of object {1} property {2}: the load procedure writes no such property.
	 */
	public static ResKey3 SKIP_PARAMETER__VALUE_OBJECT_PROPERTY;

	/**
	 * @en The parameter value {0} of object {1} property {2}: the load procedure writes no such property (a property of the device itself, e.g. its hardware type).
	 */
	public static ResKey3 SKIP_DEVICE_PARAMETER__VALUE_OBJECT_PROPERTY;

	/**
	 * @en The parameter value {0} of object type {1} property {2}: the load procedure writes no such property.
	 */
	public static ResKey3 SKIP_PARAMETER_OF_TYPE__VALUE_TYPE_PROPERTY;

	/**
	 * @en Zero fill of a stamped segment
	 */
	public static ResKey WHAT_ZERO_FILL;

	/**
	 * @en Program version of the program
	 */
	public static ResKey WHAT_APPLICATION_ID;

	/**
	 * @en Download stamp of the relative segment of load state machine {0}
	 */
	public static ResKey1 WHAT_STAMP_RELATIVE__LSM;

	/**
	 * @en The download stamp of the relative segment of load state machine {0} is the one the device computes: the download does not write every byte of the segment.
	 */
	public static ResKey1 SKIP_RELATIVE_STAMP__LSM;

	/**
	 * @en Download stamp of segment {0}
	 */
	public static ResKey1 WHAT_STAMP__SEGMENT;

	/**
	 * @en Inline data
	 */
	public static ResKey WHAT_INLINE_DATA;

	/**
	 * @en Inline data ({0})
	 */
	public static ResKey1 WHAT_INLINE_DATA_RESOURCES__RESOURCES;

	/**
	 * @en Parameters
	 */
	public static ResKey WHAT_PARAMETERS;

	/**
	 * @en {0}, static data the procedure does not write
	 */
	public static ResKey1 BLOCK_STATIC_PART__BLOCK;

	/**
	 * @en {0}, part the load procedure does not write
	 */
	public static ResKey1 BLOCK_UNWRITTEN_PART__BLOCK;

	/**
	 * @en Mask version of the program: {0} ({1})
	 */
	public static ResKey2 FACT_MASK__NUMBER_NAME;

	/**
	 * @en Program version: {0}, the program''s: {1}
	 */
	public static ResKey2 FACT_PROGRAM_VERSION__DEVICE_PROGRAM;

	/**
	 * @en Program identity (memory {0}): {1}, the image''s: {2}
	 */
	public static ResKey3 FACT_PROGRAM_IDENTITY__ADDRESS_DEVICE_IMAGE;

	/**
	 * @en Load state machine {0}: {1}
	 */
	public static ResKey2 FACT_LOAD_STATE__LSM_STATE;

	/**
	 * @en No answer
	 */
	public static ResKey FACT_NO_ANSWER;

	/**
	 * @en Not readable ({0})
	 */
	public static ResKey1 FACT_NOT_READABLE__REASON;

	/**
	 * @en A relative segment, its place in the device is not known.
	 */
	public static ResKey COMPARE_RELATIVE_SEGMENT;

	/**
	 * @en Reading {0} failed: {1}
	 */
	public static ResKey2 COMPARE_READ_FAILED__ADDRESS_REASON;

	/**
	 * @en The device has the mask version {0}, the program needs {1}.
	 */
	public static ResKey2 EXEC_MASK__DESCRIPTOR_NEEDED;

	/**
	 * @en The device has the hardware type {0}, the program expects {1}.
	 */
	public static ResKey2 EXEC_HARDWARE_TYPE__VALUE_EXPECTED;

	/**
	 * @en Object {0} property {1} is {2}, expected {3}.
	 */
	public static ResKey4 EXEC_PROPERTY__OBJECT_PROPERTY_VALUE_EXPECTED;

	/**
	 * @en Object {0} property {1} is {2}, expected {3} under the mask {4}.
	 */
	public static ResKey5 EXEC_PROPERTY_MASKED__OBJECT_PROPERTY_VALUE_EXPECTED_MASK;

	/**
	 * @en Object {0} property {1} is {2}, expected a value other than {3}.
	 */
	public static ResKey4 EXEC_PROPERTY_NOT__OBJECT_PROPERTY_VALUE_EXCLUDED;

	/**
	 * @en Object {0} property {1} is {2}, expected a value other than {3} under the mask {4}.
	 */
	public static ResKey5 EXEC_PROPERTY_NOT_MASKED__OBJECT_PROPERTY_VALUE_EXCLUDED_MASK;

	/**
	 * @en Verification of {0} failed: the device holds {1}, written was {2}.
	 */
	public static ResKey3 EXEC_VERIFY__ADDRESS_READ_WRITTEN;

	/**
	 * @en Memory {0} holds {1}, expected {2}.
	 */
	public static ResKey3 EXEC_MEMORY__ADDRESS_READ_EXPECTED;

	/**
	 * @en {0} (the segment of load state machine {1} starts at {2})
	 */
	public static ResKey3 EXEC_RELATIVE__REASON_LSM_START;

	/**
	 * @en The device names no start of the segment of load state machine {0}: property 7 of object {0} is {1}.
	 */
	public static ResKey2 EXEC_NO_SEGMENT_START__LSM_VALUE;

	/**
	 * @en Object {0} property {1} is {2}, before the download it was {3}.
	 */
	public static ResKey4 EXEC_REMEMBERED_PROPERTY__OBJECT_PROPERTY_VALUE_BEFORE;

	/**
	 * @en Memory {0} holds {1}, expected {2} under the mask {3}.
	 */
	public static ResKey4 EXEC_MEMORY_MASKED__ADDRESS_READ_EXPECTED_MASK;

	/**
	 * @en Memory {0} holds {1}, expected a value other than {2}.
	 */
	public static ResKey3 EXEC_MEMORY_NOT__ADDRESS_READ_EXCLUDED;

	/**
	 * @en Memory {0} holds {1}, expected a value other than {2} under the mask {3}.
	 */
	public static ResKey4 EXEC_MEMORY_NOT_MASKED__ADDRESS_READ_EXCLUDED_MASK;

	/**
	 * @en Load state machine {0} reports the state "{1}" after the load control "{2}", expected "{3}".
	 */
	public static ResKey4 EXEC_LOAD_STATE__LSM_STATE_CONTROL_EXPECTED;

	/**
	 * @en Load state machine {0} reports no known state after the load control "{1}", expected "{2}".
	 */
	public static ResKey3 EXEC_NO_LOAD_STATE__LSM_CONTROL_EXPECTED;

	/**
	 * @en Device descriptor (mask version): {0}
	 */
	public static ResKey1 REPORT_DESCRIPTOR__VALUE;

	/**
	 * @en {0} bytes compared, all equal.
	 */
	public static ResKey1 REPORT_BLOCK_EQUAL__COUNT;

	/**
	 * @en {0} of {1} bytes differ: {2}
	 */
	public static ResKey3 REPORT_BLOCK_DIFFERENT__DIFFERENT_COUNT_RANGES;

	/**
	 * @en Not compared: a download does not write it (its segment lacks the flag 0x80).
	 */
	public static ResKey REPORT_NOT_COMPARED;

	/**
	 * @en {0}, {1}-{2}
	 */
	public static ResKey3 BLOCK_RANGE__BLOCK_FROM_TO;

	/**
	 * @en The operation "{0}" failed: {1}
	 */
	public static ResKey2 REPORT_OPERATION_FAILED__OPERATION_REASON;

	/**
	 * @en Not read
	 */
	public static ResKey FACT_NOT_READ;

	/**
	 * @en {0} bytes could not be read: {1}
	 */
	public static ResKey2 COMPARE_NOT_READ__COUNT_RANGES;

	/**
	 * @en The program version could not be read: {0}
	 */
	public static ResKey1 READOUT_PROGRAM_VERSION_FAILED__REASON;

	/**
	 * @en The state of load state machine {0} could not be read: {1}
	 */
	public static ResKey2 READOUT_LOAD_STATE_FAILED__LSM_REASON;

	/**
	 * @en {0}: a relative segment, its place in the device is not known; it is not read.
	 */
	public static ResKey1 READOUT_RELATIVE_SEGMENT__BLOCK;

	/**
	 * @en The device answered the read of {0} with {1} bytes instead of {2}.
	 */
	public static ResKey3 READOUT_SHORT_ANSWER__ADDRESS_COUNT_EXPECTED;

	/**
	 * @en Memory {0} could not be read: {1}
	 */
	public static ResKey2 READOUT_MEMORY_FAILED__RANGE_REASON;

	/**
	 * @en {0}: three reads in a row failed, the rest from {1} on is not read.
	 */
	public static ResKey2 READOUT_BLOCK_GIVEN_UP__BLOCK_ADDRESS;

	/**
	 * @en The table pointer of object {0} has {1} bytes; the table is read where the download image has it.
	 */
	public static ResKey2 READOUT_TABLE_POINTER_LENGTH__OBJECT_LENGTH;

	/**
	 * @en The table pointer of object {0} could not be read ({1}); the table is read where the download image has it.
	 */
	public static ResKey2 READOUT_TABLE_POINTER_FAILED__OBJECT_REASON;

	/**
	 * @en Object {0}, property {1}
	 */
	public static ResKey2 READOUT_PROPERTY__OBJECT_PROPERTY;

	/**
	 * @en Property {0} of an object given by type ({1}) is not read.
	 */
	public static ResKey2 READOUT_PROPERTY_BY_TYPE__PROPERTY_TYPE;

	/**
	 * @en Property {1} of object {0} could not be read: {2}
	 */
	public static ResKey3 READOUT_PROPERTY_FAILED__OBJECT_PROPERTY_REASON;

	/**
	 * @en Reading out {0} through {1} failed: {2}
	 */
	public static ResKey3 READOUT_FAILED__DEVICE_PATH_REASON;

	/**
	 * @en Snapshot of {0} stored.
	 */
	public static ResKey1 COMMIT_SNAPSHOT__DEVICE;

	/**
	 * @en No file was uploaded.
	 */
	public static ResKey SNAPSHOT_FILE_NONE;

	/**
	 * @en The file cannot be read: {0}
	 */
	public static ResKey1 SNAPSHOT_FILE_UNREADABLE__REASON;

	/**
	 * @en The file is no JSON (at character {0}: {1}).
	 */
	public static ResKey2 SNAPSHOT_FILE_NO_JSON__OFFSET_REASON;

	/**
	 * @en The file is no snapshot of a device.
	 */
	public static ResKey SNAPSHOT_FILE_NO_SNAPSHOT;

	/**
	 * @en The file has the format version {0}; E-Home reads version {1}.
	 */
	public static ResKey2 SNAPSHOT_FILE_VERSION__VERSION_SUPPORTED;

	/**
	 * @en The file is no valid snapshot: {0}
	 */
	public static ResKey1 SNAPSHOT_FILE_INVALID__REASON;

	/**
	 * @en The snapshot was read from a device with the program {0}; this device has the program {1}.
	 */
	public static ResKey2 SNAPSHOT_OTHER_PROGRAM__SNAPSHOT_DEVICE;

	/**
	 * @en The snapshot was read from a device of mask {0}; the program of this device has mask {1}.
	 */
	public static ResKey2 SNAPSHOT_OTHER_MASK__SNAPSHOT_DEVICE;

	/**
	 * @en The file is not taken over: {0}
	 */
	public static ResKey1 SNAPSHOT_UPLOAD_REFUSED__REASON;

	/**
	 * @en Comparison of {0} with the snapshot of {1}: the device equals the download image in {2} of {3} blocks.
	 */
	public static ResKey4 SNAPSHOT_COMPARE_DONE__DEVICE_SNAPSHOT_EQUAL_BLOCKS;

	/**
	 * @en Comparison of {0} with the snapshot of {1}, whose read-out was cancelled: the device equals the download image in {2} of the {3} blocks compared.
	 */
	public static ResKey4 SNAPSHOT_COMPARE_ABORTED__DEVICE_SNAPSHOT_EQUAL_BLOCKS;

	/**
	 * @en {0} through {1}
	 */
	public static ResKey2 SNAPSHOT_LABEL__TIME_PATH;

	/**
	 * @en {0} from the file {1}
	 */
	public static ResKey2 SNAPSHOT_LABEL_FILE__TIME_FILE;

	/**
	 * @en {0} bytes in {1} ranges, {2} of them not readable
	 */
	public static ResKey3 SNAPSHOT_SUMMARY__BYTES_RANGES_UNKNOWN;

	/**
	 * @en {0}; read-out cancelled
	 */
	public static ResKey1 SNAPSHOT_SUMMARY_INCOMPLETE__SUMMARY;

	/**
	 * @en Parameters of {0} programmed
	 */
	public static ResKey1 COMMIT_PARAMETERS_PROGRAMMED__DEVICE;

	/**
	 * @en The program allows no download of the parameters only: only a full download writes into the device.
	 */
	public static ResKey ERROR_NO_PARTIAL_DOWNLOAD;

	/**
	 * @en The mask {0} names no program version: without it, a download of the parameters only cannot check that the device holds the program.
	 */
	public static ResKey1 ERROR_NO_PROGRAM_VERSION__MASK;

	/**
	 * @en The download image holds no bytes for the identity of the program at {1} (mask {0}): without them, a download of the parameters only cannot check that the device holds the program.
	 */
	public static ResKey2 ERROR_NO_PROGRAM_IDENTITY__MASK_RANGE;

	/**
	 * @en Check that object {0} property {1} holds the program version {2}
	 */
	public static ResKey3 OP_CHECK_PROGRAM_VERSION__OBJECT_PROPERTY_VALUE;

	/**
	 * @en Check that memory {0}-{1} holds the program identity {2}
	 */
	public static ResKey3 OP_CHECK_PROGRAM_IDENTITY__FROM_TO_VALUE;

	/**
	 * @en Check that load state machine {0} is loaded
	 */
	public static ResKey1 OP_CHECK_LOADED__LSM;

	/**
	 * @en The device holds the program version {0}, the program is {1}: only a full download loads the program.
	 */
	public static ResKey2 EXEC_PROGRAM_VERSION__VALUE_EXPECTED;

	/**
	 * @en The device holds {1} at {0} as the identity of the program, the program has {2}: only a full download loads the program.
	 */
	public static ResKey3 EXEC_PROGRAM_IDENTITY__ADDRESS_VALUE_EXPECTED;

	/**
	 * @en Check that object {0}, property {1} names the manufacturer {2}
	 */
	public static ResKey3 OP_CHECK_MANUFACTURER__OBJECT_PROPERTY_VALUE;

	/**
	 * @en Check that memory {0}-{1} holds the application ({2} bytes)
	 */
	public static ResKey3 OP_CHECK_APPLICATION_MEMORY__FROM_TO_COUNT;

	/**
	 * @en The device is of the manufacturer {0}, the program of the manufacturer {1}: the device is not the one the program is for.
	 */
	public static ResKey2 EXEC_MANUFACTURER__DEVICE_PROGRAM;

	/**
	 * @en The application in the device is of the manufacturer {0}, the program of the manufacturer {1}: the device is not the one the program is for.
	 */
	public static ResKey2 EXEC_APPLICATION_MANUFACTURER__DEVICE_PROGRAM;

	/**
	 * @en The device answers {0} as its manufacturer, which is no manufacturer number.
	 */
	public static ResKey1 EXEC_NO_MANUFACTURER__VALUE;

	/**
	 * @en The device holds {1} at {0}, the application of the program has {2} there: only a full download loads the program.
	 */
	public static ResKey3 EXEC_APPLICATION_MEMORY__ADDRESS_READ_EXPECTED;

	/**
	 * @en The application in the device is not the one of the project ({0}): the complete download was performed instead of the parameters only.
	 */
	public static ResKey1 REPORT_COMPLETE_INSTEAD__REASON;

	/**
	 * @en Load state machine {0} of the device is "{1}", not loaded: only a full download loads the program.
	 */
	public static ResKey2 EXEC_NOT_LOADED__LSM_STATE;

	/**
	 * @en Download the parameters into {0} ({1}) through {2}? {3} The program stays in the device; the device does not work until the download is complete.
	 */
	public static ResKey4 CONFIRM_PARAMETERS__DEVICE_ADDRESS_PATH_CHANGES;

	/**
	 * @en The download into {0} is running.
	 */
	public static ResKey1 LOCK_DOWNLOAD__DEVICE;

	/**
	 * @en The devices are being programmed.
	 */
	public static ResKey QUEUE_RUNNING;

	/**
	 * @en No device waits for its download.
	 */
	public static ResKey QUEUE_NOTHING_WAITS;

	/**
	 * @en No selected device waits for its download.
	 */
	public static ResKey QUEUE_NOTHING_SELECTED_WAITS;

	/**
	 * @en No download is running.
	 */
	public static ResKey QUEUE_NOTHING_RUNS;

	/**
	 * @en The selection holds no device with a program.
	 */
	public static ResKey QUEUE_NO_DEVICES;

	/**
	 * @en No device of the project needs a download.
	 */
	public static ResKey QUEUE_NONE_PENDING;

	/**
	 * @en Not started.
	 */
	public static ResKey QUEUE_CANCELLED;

	/**
	 * @en Aborted before the first operation.
	 */
	public static ResKey QUEUE_ABORTED;

	/**
	 * @en Aborted before operation {0} of {1}.
	 */
	public static ResKey2 QUEUE_ABORTED_AT__NUMBER_COUNT;

	/**
	 * @en The device no longer exists.
	 */
	public static ResKey QUEUE_DEVICE_DELETED;

	/**
	 * @en The download failed: {0}
	 */
	public static ResKey1 QUEUE_INTERNAL_ERROR__DETAIL;

	/**
	 * @en {0} operations done in {1,number,0.0} s.
	 */
	public static ResKey2 QUEUE_DONE__COUNT_SECONDS;

	/**
	 * @en Operation {0} "{1}" failed: {2}
	 */
	public static ResKey3 QUEUE_FAILED__NUMBER_OPERATION_REASON;

	/**
	 * @en The device waits in the queue already.
	 */
	public static ResKey QUEUE_DEVICE_WAITS;

	/**
	 * @en The account that enqueued the download no longer exists.
	 */
	public static ResKey QUEUE_PERSON_DELETED;

	/**
	 * @en Select one device whose download has ended.
	 */
	public static ResKey QUEUE_NO_REPORT;

	/**
	 * @en No program of these devices allows a download of the parameters only.
	 */
	public static ResKey QUEUE_NO_CHOICE;

	/**
	 * @en No download has ended.
	 */
	public static ResKey QUEUE_NOTHING_FINISHED;

	/**
	 * @en Full
	 */
	public static ResKey QUEUE_KIND_FULL;

	/**
	 * @en Parameters only
	 */
	public static ResKey QUEUE_KIND_PARAMETERS;

	/**
	 * @en Waiting
	 */
	public static ResKey QUEUE_STATE_WAITING;

	/**
	 * @en Running
	 */
	public static ResKey QUEUE_STATE_RUNNING;

	/**
	 * @en Done
	 */
	public static ResKey QUEUE_STATE_DONE;

	/**
	 * @en Failed
	 */
	public static ResKey QUEUE_STATE_FAILED;

	/**
	 * @en Cancelled
	 */
	public static ResKey QUEUE_STATE_CANCELLED;

	/**
	 * @en Aborted
	 */
	public static ResKey QUEUE_STATE_ABORTED;

	/**
	 * @en Program {0} devices one after another through {1}: {2} full, {3} parameters only? A device does not work until its download is complete.
	 */
	public static ResKey4 QUEUE_CONFIRM__COUNT_PATH_FULL_PARAMETERS;

	/**
	 * @en {0}: not in the snapshot.
	 */
	public static ResKey1 RESTORE_NO_TABLE__TABLE;

	/**
	 * @en The snapshot holds no start of the relative segment of load state machine {0}.
	 */
	public static ResKey1 RESTORE_NO_SEGMENT_START__LSM;

	/**
	 * @en The snapshot does not hold {0} bytes the restore writes into the relative segment of load state machine {1}, at the offsets {2}.
	 */
	public static ResKey3 RESTORE_UNKNOWN_RELATIVE__COUNT_LSM_RANGES;

	/**
	 * @en The snapshot holds no mask version.
	 */
	public static ResKey RESTORE_NO_MASK;

	/**
	 * @en The snapshot holds no program version.
	 */
	public static ResKey RESTORE_NO_PROGRAM_VERSION;

	/**
	 * @en The snapshot was read from a device with the program version {0}; the program of this device has the version {1}.
	 */
	public static ResKey2 RESTORE_OTHER_PROGRAM_VERSION__SNAPSHOT_PROGRAM;

	/**
	 * @en The snapshot was read at the individual address {0}; this device has the address {1}.
	 */
	public static ResKey2 RESTORE_OTHER_ADDRESS__SNAPSHOT_DEVICE;

	/**
	 * @en The snapshot does not hold {0} bytes the restore writes: {1}.
	 */
	public static ResKey2 RESTORE_UNKNOWN_BYTES__COUNT_RANGES;

	/**
	 * @en The snapshot does not hold the property {1} of the object {0}, which the restore writes.
	 */
	public static ResKey2 RESTORE_UNKNOWN_PROPERTY__OBJECT_PROPERTY;

	/**
	 * @en The restore is refused: {0}
	 */
	public static ResKey1 RESTORE_REFUSED__PROBLEMS;

	/**
	 * @en The restore of a snapshot into {0} is running.
	 */
	public static ResKey1 LOCK_RESTORE__DEVICE;

	/**
	 * @en Into {1}: the snapshot {0}; path to the bus: {2}.
	 */
	public static ResKey3 RESTORE_TARGET__SNAPSHOT_DEVICE_PATH;

	/**
	 * @en {0} holds the snapshot {1} already: nothing was written.
	 */
	public static ResKey2 RESTORE_IDENTICAL__DEVICE_SNAPSHOT;

	/**
	 * @en Restore of the snapshot {1} into {0} through {2} failed at operation {3}: {4}
	 */
	public static ResKey5 RESTORE_FAILED__DEVICE_SNAPSHOT_PATH_NUMBER_REASON;

	/**
	 * @en The snapshot {1} was written into {0}; reading it back failed: {2}
	 */
	public static ResKey3 RESTORE_NOT_READ_BACK__DEVICE_SNAPSHOT_REASON;

	/**
	 * @en Snapshot {1} restored into {0}: {2} operations in {3,number,0.0} s; read back, {4} of {5} blocks equal the snapshot.
	 */
	public static ResKeyN RESTORE_DONE__DEVICE_SNAPSHOT_COUNT_SECONDS_EQUAL_BLOCKS;

	static {
		initConstants(I18NConstants.class);
	}
}
