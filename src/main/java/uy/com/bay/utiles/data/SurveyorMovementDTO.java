package uy.com.bay.utiles.data;

import java.util.Date;

/**
 * Proyección liviana de un {@link JournalEntry} para el reporte de saldos de
 * encuestadores. Solo lleva campos escalares, así no se cargan las
 * transferencias/rendiciones asociadas ni sus adjuntos ({@code @Lob}).
 */
public record SurveyorMovementDTO(Long surveyorId, Date date, Operation operation, double amount, Source source,
		String detail, String obs, String studyName) {

	public static SurveyorMovementDTO of(JournalEntry entry) {
		return new SurveyorMovementDTO(entry.getSurveyor() != null ? entry.getSurveyor().getId() : null,
				entry.getDate(), entry.getOperation(), entry.getAmount(), entry.getSource(), entry.getDetail(),
				entry.getObs(), entry.getStudy() != null ? entry.getStudy().getName() : null);
	}
}
