package org.openmrs.module.rwandaemr.rest;

import lombok.Data;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.Concept;
import org.openmrs.ConceptDatatype;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.api.context.Context;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import javax.servlet.http.HttpServletResponse;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Set;

/**
 * Records triage attendance details (doctor name + attend time) as obs on an encounter.
 *
 * <p>Configure concept UUIDs with global properties:
 * <ul>
 *   <li>{@code rwandaemr.triage.attendedDoctorNameConceptUuid}</li>
 *   <li>{@code rwandaemr.triage.attendedTimeConceptUuid}</li>
 * </ul>
 */
@Controller
public class TriageAttendedRestController {

	protected final Log log = LogFactory.getLog(getClass());

	public static final String GP_DOCTOR_NAME_CONCEPT_UUID = "rwandaemr.triage.attendedDoctorNameConceptUuid";
	public static final String GP_ATTEND_TIME_CONCEPT_UUID = "rwandaemr.triage.attendedTimeConceptUuid";

	private static final String[] DATE_PATTERNS = new String[] {
			"yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
			"yyyy-MM-dd'T'HH:mm:ssXXX",
			"yyyy-MM-dd'T'HH:mm:ss.SSS",
			"yyyy-MM-dd'T'HH:mm:ss",
			"yyyy-MM-dd HH:mm:ss",
			"yyyy-MM-dd'T'HH:mm",
			"yyyy-MM-dd HH:mm",
			"yyyy-MM-dd"
	};

	private static final String[] TIME_PATTERNS = new String[] {
			"HH:mm:ss",
			"HH:mm"
	};

	@RequestMapping(value = "/rest/v1/rwandaemr/triage-attended", method = RequestMethod.POST,
			consumes = { MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE },
			produces = MediaType.APPLICATION_JSON_VALUE)
	@ResponseBody
	public Object saveTriageAttended(
			@RequestBody(required = false) TriageAttendedRequest body,
			@RequestParam(value = "encounterId", required = false) String encounterIdParam,
			@RequestParam(value = "doctorName", required = false) String doctorNameParam,
			@RequestParam(value = "attendTime", required = false) String attendTimeParam,
			HttpServletResponse response
	) {
		SimpleObject result = new SimpleObject();
		try {
			String encounterId = firstNonBlank(body != null ? body.getEncounterId() : null, encounterIdParam);
			String doctorName = firstNonBlank(body != null ? body.getDoctorName() : null, doctorNameParam);
			String attendTimeRaw = firstNonBlank(body != null ? body.getAttendTime() : null, attendTimeParam);

			if (StringUtils.isBlank(encounterId)) {
				return badRequest(response, result, "encounterId is required");
			}
			if (StringUtils.isBlank(doctorName)) {
				return badRequest(response, result, "doctorName is required");
			}
			if (StringUtils.isBlank(attendTimeRaw)) {
				return badRequest(response, result, "attendTime is required");
			}

			Encounter encounter = resolveEncounter(encounterId.trim());
			if (encounter == null) {
				response.setStatus(HttpServletResponse.SC_NOT_FOUND);
				result.put("status", "error");
				result.put("message", "Encounter not found for id: " + encounterId);
				return result;
			}

			Date attendTime = parseAttendTime(attendTimeRaw.trim());
			if (attendTime == null) {
				return badRequest(response, result,
						"attendTime must be a valid time (e.g. 12:00 or 2026-11-13T12:00:00); date is always today");
			}

			Concept doctorNameConcept = requireConfiguredConcept(GP_DOCTOR_NAME_CONCEPT_UUID);
			Concept attendTimeConcept = requireConfiguredConcept(GP_ATTEND_TIME_CONCEPT_UUID);

			Obs doctorNameObs = upsertDoctorNameObs(encounter, doctorNameConcept, doctorName.trim(), attendTime);
			Obs attendTimeObs = upsertAttendTimeObs(encounter, attendTimeConcept, attendTime);

			doctorNameObs = Context.getObsService().saveObs(doctorNameObs, "Saved triage attended doctor name");
			attendTimeObs = Context.getObsService().saveObs(attendTimeObs, "Saved triage attended time");

			result.put("status", "success");
			result.put("message", "Triage attendance saved");
			result.put("encounterId", encounter.getEncounterId());
			result.put("encounterUuid", encounter.getUuid());
			result.put("doctorName", doctorName.trim());
			result.put("attendTime", formatAttendTime(attendTime));
			result.put("doctorNameObsUuid", doctorNameObs.getUuid());
			result.put("attendTimeObsUuid", attendTimeObs.getUuid());
			return result;
		}
		catch (IllegalStateException e) {
			log.warn("Triage attended configuration/state error: " + e.getMessage());
			response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
			result.put("status", "error");
			result.put("message", e.getMessage());
			return result;
		}
		catch (Exception e) {
			log.error("Error saving triage attendance", e);
			response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
			result.put("status", "error");
			result.put("message", e.getMessage() != null ? e.getMessage() : "Failed to save triage attendance");
			return result;
		}
	}

	@RequestMapping(value = "/rest/v1/rwandaemr/triage-attended", method = RequestMethod.GET,
			produces = MediaType.APPLICATION_JSON_VALUE)
	@ResponseBody
	public Object getTriageAttended(
			@RequestParam(value = "encounterId", required = true) String encounterId,
			HttpServletResponse response
	) {
		SimpleObject result = new SimpleObject();
		try {
			if (StringUtils.isBlank(encounterId)) {
				return badRequest(response, result, "encounterId is required");
			}
			Encounter encounter = resolveEncounter(encounterId.trim());
			if (encounter == null) {
				response.setStatus(HttpServletResponse.SC_NOT_FOUND);
				result.put("status", "error");
				result.put("message", "Encounter not found for id: " + encounterId);
				return result;
			}

			Concept doctorNameConcept = requireConfiguredConcept(GP_DOCTOR_NAME_CONCEPT_UUID);
			Concept attendTimeConcept = requireConfiguredConcept(GP_ATTEND_TIME_CONCEPT_UUID);

			Obs doctorNameObs = findLatestActiveObs(encounter, doctorNameConcept);
			Obs attendTimeObs = findLatestActiveObs(encounter, attendTimeConcept);

			result.put("status", "success");
			result.put("encounterId", encounter.getEncounterId());
			result.put("encounterUuid", encounter.getUuid());
			result.put("doctorName", readDoctorName(doctorNameObs));
			result.put("attendTime", readAttendTime(attendTimeObs));
			result.put("found", doctorNameObs != null || attendTimeObs != null);
			return result;
		}
		catch (IllegalStateException e) {
			response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
			result.put("status", "error");
			result.put("message", e.getMessage());
			return result;
		}
		catch (Exception e) {
			log.error("Error reading triage attendance for encounterId=" + encounterId, e);
			response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
			result.put("status", "error");
			result.put("message", e.getMessage() != null ? e.getMessage() : "Failed to read triage attendance");
			return result;
		}
	}

	private Encounter resolveEncounter(String encounterId) {
		Encounter encounter = Context.getEncounterService().getEncounterByUuid(encounterId);
		if (encounter != null) {
			return encounter;
		}
		if (StringUtils.isNumeric(encounterId)) {
			return Context.getEncounterService().getEncounter(Integer.valueOf(encounterId));
		}
		return null;
	}

	private Concept requireConfiguredConcept(String globalProperty) {
		String uuid = StringUtils.trimToNull(
				Context.getAdministrationService().getGlobalProperty(globalProperty));
		if (uuid == null) {
			throw new IllegalStateException("Global property " + globalProperty + " is not configured");
		}
		Concept concept = Context.getConceptService().getConceptByUuid(uuid);
		if (concept == null) {
			throw new IllegalStateException("Concept not found for " + globalProperty + "=" + uuid);
		}
		return concept;
	}

	private Obs upsertDoctorNameObs(Encounter encounter, Concept concept, String value, Date obsDatetime) {
		Obs obs = prepareObs(encounter, concept, obsDatetime);
		ConceptDatatype datatype = concept.getDatatype();
		if (datatype != null && datatype.isCoded()) {
			throw new IllegalStateException("Doctor name concept " + concept.getUuid()
					+ " is coded; configure a Text concept in " + GP_DOCTOR_NAME_CONCEPT_UUID);
		}
		// Text (and most free-text style datatypes) store the doctor name in valueText.
		obs.setValueText(value);
		return obs;
	}

	private Obs upsertAttendTimeObs(Encounter encounter, Concept concept, Date value) {
		Obs obs = prepareObs(encounter, concept, value);
		ConceptDatatype datatype = concept.getDatatype();
		if (datatype != null && (datatype.isDateTime() || datatype.isDate() || datatype.isTime())) {
			if (datatype.isDate()) {
				obs.setValueDate(value);
			}
			else {
				obs.setValueDatetime(value);
			}
			return obs;
		}
		if (datatype != null && datatype.isText()) {
			// Some sites map "attend time" to a Text concept; store ISO datetime string.
			obs.setValueText(formatAttendTime(value));
			return obs;
		}
		throw new IllegalStateException("Attend time concept " + concept.getUuid()
				+ " must be Date/DateTime/Time or Text; configure " + GP_ATTEND_TIME_CONCEPT_UUID);
	}

	private Obs prepareObs(Encounter encounter, Concept concept, Date obsDatetime) {
		Obs obs = findLatestActiveObs(encounter, concept);
		if (obs == null) {
			obs = new Obs(encounter.getPatient(), concept, obsDatetime, encounter.getLocation());
			obs.setEncounter(encounter);
			return obs;
		}
		obs.setObsDatetime(obsDatetime);
		if (encounter.getLocation() != null) {
			obs.setLocation(encounter.getLocation());
		}
		return obs;
	}

	private String readDoctorName(Obs obs) {
		if (obs == null) {
			return null;
		}
		if (StringUtils.isNotBlank(obs.getValueText())) {
			return obs.getValueText();
		}
		return obs.getValueAsString(Context.getLocale());
	}

	private String readAttendTime(Obs obs) {
		if (obs == null) {
			return null;
		}
		if (obs.getValueDatetime() != null) {
			return formatAttendTime(obs.getValueDatetime());
		}
		if (obs.getValueDate() != null) {
			return formatAttendTime(obs.getValueDate());
		}
		if (StringUtils.isNotBlank(obs.getValueText())) {
			return obs.getValueText();
		}
		return null;
	}

	private String formatAttendTime(Date value) {
		return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(value);
	}

	private Obs findLatestActiveObs(Encounter encounter, Concept concept) {
		if (encounter == null || concept == null) {
			return null;
		}
		Obs latest = null;
		Set<Obs> allObs = encounter.getAllObs(false);
		if (allObs == null) {
			return null;
		}
		for (Obs obs : allObs) {
			if (obs == null || Boolean.TRUE.equals(obs.getVoided()) || obs.getConcept() == null) {
				continue;
			}
			if (!concept.equals(obs.getConcept())) {
				continue;
			}
			if (latest == null || (obs.getObsDatetime() != null
					&& (latest.getObsDatetime() == null || obs.getObsDatetime().after(latest.getObsDatetime())))) {
				latest = obs;
			}
		}
		return latest;
	}

	/**
	 * Builds attend datetime from today's date + the time entered in the form.
	 * Any date portion in the payload is ignored; only hours/minutes/seconds are kept.
	 */
	private Date parseAttendTime(String raw) {
		Calendar timeSource = null;

		for (String pattern : TIME_PATTERNS) {
			try {
				SimpleDateFormat sdf = new SimpleDateFormat(pattern);
				sdf.setLenient(false);
				Date parsed = sdf.parse(raw);
				timeSource = Calendar.getInstance();
				timeSource.setTime(parsed);
				break;
			}
			catch (ParseException ignored) {
			}
		}

		if (timeSource == null) {
			for (String pattern : DATE_PATTERNS) {
				try {
					SimpleDateFormat sdf = new SimpleDateFormat(pattern);
					sdf.setLenient(false);
					Date parsed = sdf.parse(raw);
					timeSource = Calendar.getInstance();
					timeSource.setTime(parsed);
					break;
				}
				catch (ParseException ignored) {
				}
			}
		}

		if (timeSource == null && StringUtils.isNumeric(raw)) {
			try {
				timeSource = Calendar.getInstance();
				timeSource.setTime(new Date(Long.parseLong(raw)));
			}
			catch (NumberFormatException ignored) {
			}
		}

		if (timeSource == null) {
			return null;
		}

		Calendar today = Calendar.getInstance();
		today.set(Calendar.HOUR_OF_DAY, timeSource.get(Calendar.HOUR_OF_DAY));
		today.set(Calendar.MINUTE, timeSource.get(Calendar.MINUTE));
		today.set(Calendar.SECOND, timeSource.get(Calendar.SECOND));
		today.set(Calendar.MILLISECOND, 0);
		return today.getTime();
	}

	private SimpleObject badRequest(HttpServletResponse response, SimpleObject result, String message) {
		response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
		result.put("status", "error");
		result.put("message", message);
		return result;
	}

	private String firstNonBlank(String first, String second) {
		if (StringUtils.isNotBlank(first)) {
			return first;
		}
		if (StringUtils.isNotBlank(second)) {
			return second;
		}
		return null;
	}

	@Data
	public static class TriageAttendedRequest {
		private String encounterId;
		private String doctorName;
		private String attendTime;
	}
}
