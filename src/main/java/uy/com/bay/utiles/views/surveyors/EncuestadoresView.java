package uy.com.bay.utiles.views.surveyors;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.vaadin.lineawesome.LineAwesomeIconUrl;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.confirmdialog.ConfirmDialog;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.Notification.Position;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent.Alignment;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.splitlayout.SplitLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.binder.BeanValidationBinder;
import com.vaadin.flow.data.binder.ValidationException;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.Menu;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.StreamResource;
import com.vaadin.flow.spring.data.VaadinSpringDataHelpers;

import jakarta.annotation.security.RolesAllowed;
import jakarta.persistence.criteria.Predicate;
import uy.com.bay.utiles.data.JournalEntry;
import uy.com.bay.utiles.data.Operation;
import uy.com.bay.utiles.data.Source;
import uy.com.bay.utiles.data.Surveyor;
import uy.com.bay.utiles.services.ExcelReportGenerator;
import uy.com.bay.utiles.services.ExpenseReportFileService;
import uy.com.bay.utiles.services.SurveyorMovementsExcelGenerator;
import uy.com.bay.utiles.services.ExpenseTransferFileService;
import uy.com.bay.utiles.services.JournalEntryService;
import uy.com.bay.utiles.services.SurveyorService;

@PageTitle("Encuestadores")
@Route("surveyors/:encuestadorID?/:action?(edit)")
@Menu(order = 1, icon = LineAwesomeIconUrl.USER_ALT_SOLID)
@RolesAllowed("ADMIN")
public class EncuestadoresView extends Div implements BeforeEnterObserver {

	private final String ENCUESTADOR_ID = "encuestadorID";
	private final String ENCUESTADOR_EDIT_ROUTE_TEMPLATE = "surveyors/%s/edit";

	private final Grid<Surveyor> grid = new Grid<>(Surveyor.class, false);

	private TextField firstName;
	private TextField lastName;
	private TextField ci;
	private TextField SurveyToGoId;
	private TextField balance;
	private TextField login;

	private Button addButton;
	private TextField firstNameFilter;
	private TextField lastNameFilter;
	private TextField ciFilter;
	private TextField surveyToGoIdFilter;

	private final Button cancel = new Button("Cancel");
	private final Button save = new Button("Save");
	private Button deleteButton; // Added deleteButton declaration
	private final Button viewMovements = new Button("Ver movimientos de gastos");
	private final Button liquidarDeudas = new Button("Liquidar deudas");

	private final BeanValidationBinder<Surveyor> binder;

	private Surveyor encuestador;
	private Div editorLayoutDiv; // Added field declaration

	private final SurveyorService encuestadorService;
	private final JournalEntryService journalEntryService;
	private final ExpenseTransferFileService expenseTransferFileService;
	private final ExpenseReportFileService expenseReportFileService;

	public EncuestadoresView(SurveyorService encuestadorService, JournalEntryService journalEntryService,
			ExpenseTransferFileService expenseTransferFileService, ExpenseReportFileService expenseReportFileService) {
		this.encuestadorService = encuestadorService;
		this.journalEntryService = journalEntryService;
		this.expenseTransferFileService = expenseTransferFileService;
		this.expenseReportFileService = expenseReportFileService;
		this.binder = new BeanValidationBinder<>(Surveyor.class); // Moved initialization here
		addClassNames("encuestadores-view");

		// Create UI
		SplitLayout splitLayout = new SplitLayout();

		addButton = new Button("Agregar Encuestador");
		addButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);

		deleteButton = new Button("Borrar");
		deleteButton.addThemeVariants(ButtonVariant.LUMO_ERROR);
		deleteButton.setEnabled(false);

		firstNameFilter = new TextField();
		firstNameFilter.setPlaceholder("Nombre...");
		firstNameFilter.setClearButtonVisible(true);
		firstNameFilter.setWidth("100%");
		firstNameFilter.addValueChangeListener(e -> refreshGrid()); // Asume que refreshGrid() llama a
																	// dataProvider.refreshAll()

		lastNameFilter = new TextField();
		lastNameFilter.setPlaceholder("Apellido...");
		lastNameFilter.setClearButtonVisible(true);
		lastNameFilter.setWidth("100%");
		lastNameFilter.addValueChangeListener(e -> refreshGrid());

		ciFilter = new TextField();
		ciFilter.setPlaceholder("CI...");
		ciFilter.setClearButtonVisible(true);
		ciFilter.setWidth("100%");
		ciFilter.addValueChangeListener(e -> refreshGrid());

		surveyToGoIdFilter = new TextField();
		surveyToGoIdFilter.setPlaceholder("Survey To Go Id...");
		surveyToGoIdFilter.setClearButtonVisible(true);
		surveyToGoIdFilter.setWidth("100%");
		surveyToGoIdFilter.addValueChangeListener(e -> refreshGrid());

		setupButtonListeners(); // Call to new method

		createGridLayout(splitLayout);
		createEditorLayout(splitLayout);

		add(splitLayout);

		// Configure Grid
		grid.addColumn("firstName").setHeader("Nombre").setAutoWidth(true);
		grid.addColumn("lastName").setHeader("Apellido").setAutoWidth(true);
		grid.addColumn("ci").setHeader("CI").setAutoWidth(true);
		grid.addColumn("surveyToGoId").setHeader("Survey To Go Id").setAutoWidth(true);

		// Filtering is delegated to the database so it applies to the whole dataset
		// (not just the page currently fetched) and pagination/count stay correct.
		grid.setItems(query -> encuestadorService
				.list(VaadinSpringDataHelpers.toSpringPageRequest(query), buildFilterSpecification()).stream());
		grid.addThemeVariants(GridVariant.LUMO_NO_BORDER);

		// when a row is selected or deselected, populate form
		grid.asSingleSelect().addValueChangeListener(event -> {
			if (event.getValue() != null) {
				UI.getCurrent().navigate(String.format(ENCUESTADOR_EDIT_ROUTE_TEMPLATE, event.getValue().getId()));
			} else {
				clearForm();
				UI.getCurrent().navigate(EncuestadoresView.class);
			}
		});

		// Configure Form
		// binder = new BeanValidationBinder<>(Encuestador.class); // Removed from here

		// Bind fields. This is where you'd define e.g. validation rules

		binder.bindInstanceFields(this);
	}

	private void setupButtonListeners() {
		addButton.addClickListener(e -> {
			clearForm();
			this.encuestador = new Surveyor();
			binder.readBean(this.encuestador);
			if (this.editorLayoutDiv != null) {
				this.editorLayoutDiv.setVisible(true);
			}
			if (this.deleteButton != null) {
				this.deleteButton.setEnabled(false);
			}
		});

		deleteButton.addClickListener(e -> {
			if (this.encuestador != null && this.encuestador.getId() != null) {
				ConfirmDialog dialog = new ConfirmDialog();
				dialog.setHeader("Confirmar Borrado");
				dialog.setText(
						"¿Estás seguro de que quieres borrar este encuestador? Esta acción no se puede deshacer.");
				dialog.setCancelable(true);
				dialog.setConfirmText("Borrar");
				dialog.setConfirmButtonTheme("error primary");

				dialog.addConfirmListener(event -> {
					try {
						encuestadorService.delete(this.encuestador.getId());
						clearForm();
						refreshGrid();
						Notification.show("Encuestador borrado exitosamente.", 3000,
								Notification.Position.BOTTOM_START);
					} catch (Exception ex) {
						Notification.show("Error al borrar el encuestador: " + ex.getMessage(), 5000,
								Notification.Position.MIDDLE).addThemeVariants(NotificationVariant.LUMO_ERROR);
					}
				});
				dialog.open();
			}
		});

		cancel.addClickListener(e -> {
			clearForm();
			refreshGrid();
		});

		save.addClickListener(e -> {
			try {
				if (this.encuestador == null) {
					this.encuestador = new Surveyor();
				}
				binder.writeBean(this.encuestador);
				encuestadorService.save(this.encuestador);
				clearForm();
				refreshGrid();
				Notification.show("Data updated");
				UI.getCurrent().navigate(EncuestadoresView.class);
			} catch (ObjectOptimisticLockingFailureException exception) {
				Notification n = Notification.show(
						"Error updating the data. Somebody else has updated the record while you were making changes.");
				n.setPosition(Position.MIDDLE);
				n.addThemeVariants(NotificationVariant.LUMO_ERROR);
			} catch (ValidationException validationException) {
				Notification.show("Failed to update the data. Check again that all values are valid");
			}
		});
	}

	@Override
	public void beforeEnter(BeforeEnterEvent event) {
		Optional<Long> encuestadorId = event.getRouteParameters().get(ENCUESTADOR_ID).map(Long::parseLong);
		if (encuestadorId.isPresent()) {
			Optional<Surveyor> encuestadorFromBackend = encuestadorService.get(encuestadorId.get());
			if (encuestadorFromBackend.isPresent()) {
				populateForm(encuestadorFromBackend.get());
			} else {
				Notification.show(
						String.format("The requested encuestador was not found, ID = %s", encuestadorId.get()), 3000,
						Notification.Position.BOTTOM_START);
				// when a row is selected but the data is no longer available,
				// refresh grid
				refreshGrid();
				event.forwardTo(EncuestadoresView.class);
			}
		}
	}

	private void createEditorLayout(SplitLayout splitLayout) {
		this.editorLayoutDiv = new Div(); // Changed to use the class field
		this.editorLayoutDiv.setClassName("editor-layout");

		Div editorDiv = new Div();
		editorDiv.setClassName("editor");
		editorLayoutDiv.add(editorDiv);

		FormLayout formLayout = new FormLayout();
		firstName = new TextField("First Name");
		lastName = new TextField("Last Name");
		ci = new TextField("Ci");
		login = new TextField("Usuario Ucontact/Dooblo");
		SurveyToGoId = new TextField("Survey To Go Id");
		balance = new TextField("Balance");
		balance.setReadOnly(true);
		formLayout.add(firstName, lastName, ci, SurveyToGoId,login, balance);

		editorDiv.add(formLayout);
		viewMovements.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
		viewMovements.addClickListener(e -> showJournalEntriesDialog());
		liquidarDeudas.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
		liquidarDeudas.addClickListener(e -> showLiquidationDialog());

		editorDiv.add(viewMovements);
		editorDiv.add(liquidarDeudas);
		createButtonLayout(this.editorLayoutDiv);

		splitLayout.addToSecondary(this.editorLayoutDiv);
		this.editorLayoutDiv.setVisible(false); // Set initial visibility
	}

	private void createButtonLayout(Div editorLayoutDiv) {
		HorizontalLayout buttonLayout = new HorizontalLayout();
		buttonLayout.setClassName("button-layout");
		cancel.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
		save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);

		buttonLayout.add(save, deleteButton, cancel);
		editorLayoutDiv.add(buttonLayout);
	}

	private void createGridLayout(SplitLayout splitLayout) {
		Div wrapper = new Div();
		wrapper.setClassName("grid-wrapper");
		wrapper.setWidthFull(); // Ensure wrapper takes full width

		// Title Layout
		H2 title = new H2("Encuestadores");

		Button exportButton = new Button("Exportar");
		exportButton.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
		exportButton.addClickListener(e -> showExportDialog());

		Button balancesReportButton = new Button("Reporte de saldos");
		balancesReportButton.addThemeVariants(ButtonVariant.LUMO_CONTRAST);
		balancesReportButton.getElement().setAttribute("title",
				"Descarga un Excel con el saldo de cada encuestador y el detalle de sus movimientos");
		Anchor balancesReportLink = new Anchor(createBalancesReportStreamResource(), "");
		balancesReportLink.getElement().setAttribute("download", true);
		balancesReportLink.add(balancesReportButton);

		HorizontalLayout titleLayout = new HorizontalLayout(title, addButton, exportButton, balancesReportLink);
		titleLayout.setWidthFull();
		titleLayout.setAlignItems(Alignment.BASELINE); // Align items nicely
		titleLayout.setFlexGrow(1, title); // Title takes available space

		// Filter Layout
		HorizontalLayout filterLayout = new HorizontalLayout();
		filterLayout.setWidthFull();
		filterLayout.add(firstNameFilter, lastNameFilter, ciFilter, surveyToGoIdFilter);

		wrapper.add(titleLayout);
		wrapper.add(filterLayout);
		wrapper.add(grid);
		splitLayout.addToPrimary(wrapper);
	}

	private void refreshGrid() {
		grid.select(null);
		grid.getDataProvider().refreshAll();
	}

	/**
	 * Builds a {@link Specification} from the current filter fields so the database
	 * performs the filtering. The values are read lazily on every fetch, so a call
	 * to {@link #refreshGrid()} after a filter changes re-applies them.
	 */
	private Specification<Surveyor> buildFilterSpecification() {
		String firstNameValue = firstNameFilter.getValue() != null ? firstNameFilter.getValue().trim() : "";
		String lastNameValue = lastNameFilter.getValue() != null ? lastNameFilter.getValue().trim() : "";
		String ciValue = ciFilter.getValue() != null ? ciFilter.getValue().trim() : "";
		String surveyToGoIdValue = surveyToGoIdFilter.getValue() != null ? surveyToGoIdFilter.getValue().trim() : "";

		return (root, query, cb) -> {
			List<Predicate> predicates = new ArrayList<>();
			if (!firstNameValue.isEmpty()) {
				predicates.add(cb.like(cb.lower(root.get("firstName")), "%" + firstNameValue.toLowerCase() + "%"));
			}
			if (!lastNameValue.isEmpty()) {
				predicates.add(cb.like(cb.lower(root.get("lastName")), "%" + lastNameValue.toLowerCase() + "%"));
			}
			if (!ciValue.isEmpty()) {
				predicates.add(cb.like(cb.lower(root.get("ci")), "%" + ciValue.toLowerCase() + "%"));
			}
			if (!surveyToGoIdValue.isEmpty()) {
				predicates.add(cb.like(cb.lower(root.get("surveyToGoId")), "%" + surveyToGoIdValue.toLowerCase() + "%"));
			}
			return cb.and(predicates.toArray(new Predicate[0]));
		};
	}

	private void clearForm() {
		populateForm(null);
	}

	private void populateForm(Surveyor value) {
		this.encuestador = value;
		binder.readBean(this.encuestador);
		this.viewMovements.setEnabled(value != null && value.getId() != null);
		this.liquidarDeudas.setEnabled(value != null && value.getId() != null);
		if (this.editorLayoutDiv != null) {
			this.editorLayoutDiv.setVisible(value != null);
		}
		if (this.deleteButton != null) {
			this.deleteButton.setEnabled(value != null && value.getId() != null);
		}
	}

	private void showJournalEntriesDialog() {
		if (this.encuestador != null) {
			Dialog dialog = new Dialog();
			dialog.setCloseOnEsc(true);
			dialog.setCloseOnOutsideClick(true);
			dialog.setWidth("80%");
			dialog.setHeaderTitle("Movimientos de Gasto");

			List<JournalEntry> journalEntries = journalEntryService.findBySurveyor(this.encuestador);
			JournalEntryGrid grid = new JournalEntryGrid(expenseTransferFileService, expenseReportFileService);
			grid.setJournalEntries(journalEntries);

			dialog.add(grid);

			Button closeButton = new Button("Cerrar", e -> dialog.close());
			closeButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY);

			Button exportButton = new Button("Exportar");
			exportButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
			Anchor downloadLink = new Anchor(createExcelStreamResource(this.encuestador, journalEntries), "");
			downloadLink.getElement().setAttribute("download", true);
			downloadLink.add(exportButton);

			dialog.getFooter().add(downloadLink, closeButton);

			dialog.open();
		}
	}

	private void showExportDialog() {
		Dialog dialog = new Dialog();
		dialog.setHeaderTitle("Exportar Encuestadores");
		dialog.setCloseOnEsc(true);
		dialog.setCloseOnOutsideClick(true);

		Paragraph message = new Paragraph("Indicar la fecha hasta cuando se debe considerar las transferencias");
		DatePicker transferDatePicker = new DatePicker();
		
		transferDatePicker.setLocale(new Locale("es", "UY"));

		VerticalLayout content = new VerticalLayout(message, transferDatePicker);
		content.setPadding(false);
		content.setSpacing(false);
		dialog.add(content);

		Button downloadButton = new Button("Descargar");
		downloadButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
		Anchor downloadLink = new Anchor(createSurveyorExcelStreamResource(transferDatePicker), "");
		downloadLink.getElement().setAttribute("download", true);
		downloadLink.add(downloadButton);

		Button closeButton = new Button("Cerrar", e -> dialog.close());
		closeButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY);

		dialog.getFooter().add(downloadLink, closeButton);
		dialog.open();
	}

	private StreamResource createSurveyorExcelStreamResource(DatePicker transferDatePicker) {
		return new StreamResource("encuestadores.xlsx", () -> {
			try {
				List<Surveyor> surveyors = encuestadorService.findAll();
				LocalDate fromDate = transferDatePicker.getValue();
				Map<Long, Double> transferSums = journalEntryService.sumTransferAmountsBySurveyor(fromDate);
				ByteArrayOutputStream excelOutput = ExcelReportGenerator.generateSurveyorExcel(surveyors, transferSums);
				return new ByteArrayInputStream(excelOutput.toByteArray());
			} catch (IOException e) {
				Notification.show("Error al generar el archivo Excel", 3000, Notification.Position.MIDDLE)
						.addThemeVariants(NotificationVariant.LUMO_ERROR);
				return new ByteArrayInputStream(new byte[0]);
			}
		});
	}

	private StreamResource createBalancesReportStreamResource() {
		String date = LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"));
		return new StreamResource("saldos_encuestadores_" + date + ".xlsx", () -> {
			try {
				List<Surveyor> surveyors = encuestadorService.findAll();
				ByteArrayOutputStream excelOutput = SurveyorMovementsExcelGenerator.generateBalancesReport(surveyors,
						journalEntryService.findAllSurveyorMovements());
				return new ByteArrayInputStream(excelOutput.toByteArray());
			} catch (IOException e) {
				Notification.show("Error al generar el reporte de saldos", 3000, Notification.Position.MIDDLE)
						.addThemeVariants(NotificationVariant.LUMO_ERROR);
				return new ByteArrayInputStream(new byte[0]);
			}
		});
	}

	private StreamResource createExcelStreamResource(Surveyor surveyor, List<JournalEntry> journalEntries) {
		return new StreamResource(movementsFileName(surveyor), () -> {
			try {
				ByteArrayOutputStream excelOutput = SurveyorMovementsExcelGenerator.generate(surveyor, journalEntries);
				return new ByteArrayInputStream(excelOutput.toByteArray());
			} catch (IOException e) {
				Notification.show("Error al generar el archivo Excel", 3000, Notification.Position.MIDDLE)
						.addThemeVariants(NotificationVariant.LUMO_ERROR);
				return new ByteArrayInputStream(new byte[0]);
			}
		});
	}

	private static String movementsFileName(Surveyor surveyor) {
		String name = surveyor != null ? surveyor.getName().trim() : "";
		// Sin tildes ni caracteres especiales para que el nombre de archivo sea seguro
		name = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
				.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
		String date = LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"));
		return "movimientos_gasto" + (name.isEmpty() ? "" : "_" + name) + "_" + date + ".xlsx";
	}

	private void showLiquidationDialog() {
		Dialog dialog = new Dialog();
		dialog.setHeaderTitle("Liquidar Deudas");

		dialog.setWidth("20%");

		TextField amountField = new TextField("Monto de liquidación parcial");

		Button liquidatePartialButton = new Button("Liquidar parcial");
		Button liquidateTotalButton = new Button("Liquidar Total");

		liquidateTotalButton.addThemeVariants(ButtonVariant.LUMO_SUCCESS);
		liquidatePartialButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);

		liquidateTotalButton.addClickListener(e -> {
			JournalEntry entry = new JournalEntry();
			entry.setDetail("Liquidación total de gastos del encuestador");
			entry.setDate(new Date());
			entry.setOperation(Operation.CREDITO);
			entry.setAmount(encuestador.getBalance());
			entry.setSurveyor(encuestador);
			entry.setSource(Source.LIQUIDACION);
			journalEntryService.save(entry);

			encuestador.setBalance(0);
			encuestadorService.save(encuestador);

			Notification.show("Liquidación total realizada con éxito.", 3000, Notification.Position.BOTTOM_START);
			dialog.close();
			refreshGrid();
			populateForm(encuestador);
		});

		liquidatePartialButton.addClickListener(e -> {
			try {
				double amount = Double.parseDouble(amountField.getValue());
				if (amount <= 0) {
					Notification.show("El monto debe ser un número positivo.", 3000, Notification.Position.MIDDLE)
							.addThemeVariants(NotificationVariant.LUMO_ERROR);
					return;
				}
				if (amount > encuestador.getBalance()) {
					Notification.show("El monto no puede ser mayor al balance del encuestador.", 3000,
							Notification.Position.MIDDLE).addThemeVariants(NotificationVariant.LUMO_ERROR);
					return;
				}

				JournalEntry entry = new JournalEntry();
				entry.setDetail("Liquidación parcial de gastos del encuestador");
				entry.setDate(new Date());
				entry.setOperation(Operation.CREDITO);
				entry.setAmount(amount);
				entry.setSurveyor(encuestador);
				journalEntryService.save(entry);

				encuestador.setBalance(encuestador.getBalance() - amount);
				encuestadorService.save(encuestador);

				Notification.show("Liquidación parcial realizada con éxito.", 3000, Notification.Position.BOTTOM_START);
				dialog.close();
				refreshGrid();
				populateForm(encuestador);
			} catch (NumberFormatException ex) {
				Notification.show("Por favor, "
						+ "se un monto válido.", 3000, Notification.Position.MIDDLE)
						.addThemeVariants(NotificationVariant.LUMO_ERROR);
			}
		});

		dialog.add(amountField);
		dialog.getFooter().add(liquidatePartialButton, liquidateTotalButton);

		dialog.open();
	}
}
