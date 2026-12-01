package org.openmrs.module.rwandaemr.fragment.controller.patient;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Concept;
import org.openmrs.Obs;
import org.openmrs.Patient;
import org.openmrs.Person;
import org.openmrs.api.ConceptService;
import org.openmrs.api.ObsService;
import org.openmrs.api.context.Context;
import org.openmrs.module.emrapi.patient.PatientDomainWrapper;
import org.openmrs.ui.framework.annotation.InjectBeans;
import org.openmrs.ui.framework.annotation.SpringBean;
import org.openmrs.ui.framework.fragment.FragmentConfiguration;
import org.openmrs.ui.framework.fragment.FragmentModel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Patient dashboard widget showing the most recent vital signs in a compact table.
 */
public class LatestVitalsFragmentController {

	public static final String HEART_RATE_UUID = "3ce93824-26fe-102b-80cb-0017a47871b2";
	public static final String WEIGHT_UUID = "3ce93b62-26fe-102b-80cb-0017a47871b2";
	public static final String SYSTOLIC_UUID = "3ce934fa-26fe-102b-80cb-0017a47871b2";
	public static final String DIASTOLIC_UUID = "3ce93694-26fe-102b-80cb-0017a47871b2";
	public static final String TEMPERATURE_UUID = "3ce939d2-26fe-102b-80cb-0017a47871b2";
	public static final String RESPIRATORY_RATE_UUID = "3ceb11f8-26fe-102b-80cb-0017a47871b2";
	public static final String OXYGEN_SATURATION_UUID = "3ce9401c-26fe-102b-80cb-0017a47871b2";
	/** Pain (0-10) used on triage/emergency forms */
	public static final String PAIN_SCORE_UUID = "65d4db28-eb1f-5445-81a1-9d765d32911f";
	public static final String GP_PAIN_SCORE_CONCEPT_UUID = "rwandaemr.vitals.painScoreConceptUuid";

	public void controller(FragmentConfiguration config,
						   FragmentModel model,
						   @SpringBean("obsService") ObsService obsService,
						   @SpringBean("conceptService") ConceptService conceptService,
						   @InjectBeans PatientDomainWrapper patientWrapper) {

		config.require("patient");
		Object patientObj = config.get("patient");
		if (patientObj instanceof Patient) {
			patientWrapper.setPatient((Patient) patientObj);
			config.addAttribute("patient", patientWrapper);
		}
		else if (patientObj instanceof PatientDomainWrapper) {
			patientWrapper = (PatientDomainWrapper) patientObj;
		}

		Patient patient = patientWrapper.getPatient();
		Locale locale = Context.getLocale() != null ? Context.getLocale() : Locale.ENGLISH;

		Map<String, Obs> latestByConcept = loadLatestObsByConcept(patient, obsService, conceptService);

		List<VitalRow> rows = new ArrayList<VitalRow>();
		rows.add(numericRow("Heart Rate", "HR", latestByConcept.get(HEART_RATE_UUID), "bpm", locale));
		rows.add(numericRow("Weight", "Wt", latestByConcept.get(WEIGHT_UUID), "kg", locale));
		rows.add(bloodPressureRow(latestByConcept.get(SYSTOLIC_UUID), latestByConcept.get(DIASTOLIC_UUID)));
		rows.add(numericRow("Temperature", "Temp", latestByConcept.get(TEMPERATURE_UUID), "\u00b0C", locale));
		rows.add(numericRow("Respiratory Rate", "RR", latestByConcept.get(RESPIRATORY_RATE_UUID), "/min", locale));
		rows.add(numericRow("Oxygen Saturation", "SpO\u2082", latestByConcept.get(OXYGEN_SATURATION_UUID), "%", locale));
		rows.add(painRow(latestByConcept.get(resolvePainConceptUuid()), locale));

		Date mostRecent = null;
		boolean anyValue = false;
		for (VitalRow row : rows) {
			if (row.hasValue()) {
				anyValue = true;
			}
			if (row.getObsDatetime() != null
					&& (mostRecent == null || row.getObsDatetime().after(mostRecent))) {
				mostRecent = row.getObsDatetime();
			}
		}

		model.addAttribute("patient", patientWrapper);
		model.addAttribute("vitalRows", rows);
		model.addAttribute("hasVitals", anyValue);
		model.addAttribute("recordedAt", mostRecent);
		model.addAttribute("label", config.get("label"));
	}

	private Map<String, Obs> loadLatestObsByConcept(Patient patient, ObsService obsService,
													ConceptService conceptService) {
		Map<String, Obs> latest = new LinkedHashMap<String, Obs>();
		List<String> conceptUuids = new ArrayList<String>();
		Collections.addAll(conceptUuids,
				HEART_RATE_UUID, WEIGHT_UUID, SYSTOLIC_UUID, DIASTOLIC_UUID,
				TEMPERATURE_UUID, RESPIRATORY_RATE_UUID, OXYGEN_SATURATION_UUID,
				resolvePainConceptUuid());

		List<Concept> concepts = new ArrayList<Concept>();
		for (String uuid : conceptUuids) {
			Concept concept = conceptService.getConceptByUuid(uuid);
			if (concept != null) {
				concepts.add(concept);
			}
		}
		if (concepts.isEmpty() || patient == null) {
			return latest;
		}

		List<Obs> observations = obsService.getObservations(
				Collections.<Person>singletonList(patient),
				null,
				concepts,
				null,
				null,
				null,
				Collections.singletonList("obsDatetime"),
				null,
				null,
				null,
				null,
				false);

		if (observations == null) {
			return latest;
		}
		for (Obs obs : observations) {
			if (obs == null || obs.getConcept() == null || Boolean.TRUE.equals(obs.getVoided())) {
				continue;
			}
			String uuid = obs.getConcept().getUuid();
			Obs existing = latest.get(uuid);
			if (existing == null || isNewer(obs.getObsDatetime(), existing.getObsDatetime())) {
				latest.put(uuid, obs);
			}
		}
		return latest;
	}

	private boolean isNewer(Date candidate, Date current) {
		if (candidate == null) {
			return false;
		}
		return current == null || candidate.after(current);
	}

	private String resolvePainConceptUuid() {
		String configured = StringUtils.trimToNull(
				Context.getAdministrationService().getGlobalProperty(GP_PAIN_SCORE_CONCEPT_UUID));
		return configured != null ? configured : PAIN_SCORE_UUID;
	}

	private VitalRow numericRow(String label, String shortLabel, Obs obs, String unit, Locale locale) {
		if (obs == null) {
			return VitalRow.empty(label, shortLabel, unit);
		}
		String value;
		if (obs.getValueNumeric() != null) {
			value = formatNumber(obs.getValueNumeric());
		}
		else {
			value = StringUtils.trimToNull(obs.getValueAsString(locale));
		}
		return new VitalRow(label, shortLabel, value, unit, obs.getObsDatetime());
	}

	private VitalRow bloodPressureRow(Obs systolicObs, Obs diastolicObs) {
		if (systolicObs == null && diastolicObs == null) {
			return VitalRow.empty("Blood Pressure", "BP", "mmHg");
		}
		String systolic = systolicObs != null && systolicObs.getValueNumeric() != null
				? formatNumber(systolicObs.getValueNumeric()) : "-";
		String diastolic = diastolicObs != null && diastolicObs.getValueNumeric() != null
				? formatNumber(diastolicObs.getValueNumeric()) : "-";
		Date when = null;
		if (systolicObs != null && systolicObs.getObsDatetime() != null) {
			when = systolicObs.getObsDatetime();
		}
		if (diastolicObs != null && diastolicObs.getObsDatetime() != null
				&& (when == null || diastolicObs.getObsDatetime().after(when))) {
			when = diastolicObs.getObsDatetime();
		}
		return new VitalRow("Blood Pressure", "BP", systolic + "/" + diastolic, "mmHg", when);
	}

	private VitalRow painRow(Obs obs, Locale locale) {
		if (obs == null) {
			return VitalRow.empty("Pain Score", "Pain", "/10");
		}
		String value;
		if (obs.getValueNumeric() != null) {
			value = formatNumber(obs.getValueNumeric());
		}
		else {
			value = StringUtils.trimToNull(obs.getValueAsString(locale));
		}
		return new VitalRow("Pain Score", "Pain", value, "/10", obs.getObsDatetime());
	}

	private static String formatNumber(Double value) {
		return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
	}

	public static class VitalRow {
		private final String label;
		private final String shortLabel;
		private final String value;
		private final String unit;
		private final Date obsDatetime;

		private VitalRow(String label, String shortLabel, String value, String unit, Date obsDatetime) {
			this.label = label;
			this.shortLabel = shortLabel;
			this.value = value;
			this.unit = unit;
			this.obsDatetime = obsDatetime;
		}

		public static VitalRow empty(String label, String shortLabel, String unit) {
			return new VitalRow(label, shortLabel, null, unit, null);
		}

		public String getLabel() {
			return label;
		}

		public String getShortLabel() {
			return shortLabel;
		}

		public String getValue() {
			return value;
		}

		public String getUnit() {
			return unit;
		}

		public Date getObsDatetime() {
			return obsDatetime;
		}

		public boolean hasValue() {
			return StringUtils.isNotBlank(value);
		}

		public String getDisplayValue() {
			return hasValue() ? value : "—";
		}
	}
}
