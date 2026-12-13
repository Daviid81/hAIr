package es.hair.backend.citas.service;

import es.hair.backend.citas.CitasException;
import es.hair.backend.citas.dto.AgendaAdminDtos.PlantillaImportacionResponse;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
public class PlantillaCalendarioService {

    private static final Logger log = LoggerFactory.getLogger(PlantillaCalendarioService.class);
    private static final long TAMANO_MAXIMO_BYTES = 1_048_576;
    private static final int FILA_CABECERA = 3;
    private static final int PRIMERA_FILA_DIA = 4;

    private final AgendaAdminService agenda;
    private final Path directorio;

    public PlantillaCalendarioService(
            AgendaAdminService agenda,
            @Value("${app.agenda.plantillas-directory:./data/plantillas}") String directorio) {
        this.agenda = Objects.requireNonNull(agenda);
        this.directorio = Path.of(directorio).toAbsolutePath().normalize();
    }

    public PlantillaImportacionResponse importar(MultipartFile archivo, Long adminId) {
        if (archivo == null || archivo.isEmpty()) {
            throw solicitudInvalida("Selecciona una plantilla .xlsx.");
        }
        if (archivo.getSize() > TAMANO_MAXIMO_BYTES) {
            throw solicitudInvalida("La plantilla no puede superar 1 MB.");
        }
        String nombreOriginal = obtenerNombreOriginal(archivo.getOriginalFilename());
        if (!nombreOriginal.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw solicitudInvalida("El archivo debe ser una plantilla .xlsx.");
        }

        byte[] contenido;
        try {
            contenido = archivo.getBytes();
        } catch (IOException e) {
            throw new CitasException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "No se pudo leer la plantilla mensual.");
        }

        PlantillaMensual plantilla = leerPlantilla(contenido);
        String nombreAlmacenado = UUID.randomUUID() + ".xlsx";
        Path rutaAlmacenada = directorio.resolve(nombreAlmacenado).normalize();
        if (!rutaAlmacenada.startsWith(directorio)) {
            throw new IllegalStateException("La ruta de almacenamiento de la plantilla no es válida.");
        }

        try {
            Files.createDirectories(directorio);
            Files.write(rutaAlmacenada, contenido, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new CitasException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "No se pudo guardar la plantilla mensual.");
        }

        try {
            return agenda.importarPlantilla(
                    adminId,
                    nombreOriginal,
                    nombreAlmacenado,
                    contenido.length,
                    sha256(contenido),
                    plantilla.mes(),
                    plantilla.diasBloqueados());
        } catch (RuntimeException e) {
            try {
                Files.deleteIfExists(rutaAlmacenada);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
                log.error("No se pudo limpiar el archivo tras fallar su importación: {}",
                        nombreAlmacenado, cleanupError);
            }
            throw e;
        }
    }

    private PlantillaMensual leerPlantilla(byte[] contenido) {
        try (ByteArrayInputStream input = new ByteArrayInputStream(contenido);
             Workbook workbook = WorkbookFactory.create(input)) {
            if (!(workbook instanceof XSSFWorkbook)) {
                throw solicitudInvalida("El archivo debe estar en formato .xlsx.");
            }
            Sheet hoja = workbook.getSheet("Cierres");
            if (hoja == null) {
                throw solicitudInvalida("La plantilla debe incluir una hoja llamada «Cierres».");
            }
            validarCabeceras(hoja.getRow(FILA_CABECERA));

            YearMonth mes = null;
            List<LocalDate> fechas = new ArrayList<>();
            List<LocalDate> diasBloqueados = new ArrayList<>();
            for (int indice = PRIMERA_FILA_DIA; indice <= hoja.getLastRowNum(); indice++) {
                Row fila = hoja.getRow(indice);
                if (fila == null) {
                    continue;
                }
                String fechaTexto = texto(fila.getCell(0));
                String nombreDia = texto(fila.getCell(1));
                String cierre = texto(fila.getCell(2)).toUpperCase(Locale.ROOT);
                if (fechaTexto.isEmpty() && nombreDia.isEmpty() && cierre.isEmpty()) {
                    continue;
                }
                if (fechaTexto.isEmpty() || nombreDia.isEmpty()
                        || (!cierre.isEmpty() && !"X".equals(cierre))) {
                    throw solicitudInvalida(
                            "Cada fila debe tener fecha y día; la columna de cierre solo admite una X o estar vacía.");
                }
                LocalDate fecha = parsearFecha(fechaTexto);
                String diaEsperado = fecha.getDayOfWeek()
                        .getDisplayName(TextStyle.FULL, Locale.forLanguageTag("es"));
                if (!diaEsperado.equalsIgnoreCase(nombreDia)) {
                    throw solicitudInvalida("El día de la semana no coincide con la fecha de la plantilla.");
                }
                YearMonth mesFila = YearMonth.from(fecha);
                if (mes == null) {
                    mes = mesFila;
                } else if (!mes.equals(mesFila)) {
                    throw solicitudInvalida("La plantilla solo puede contener días de un mismo mes.");
                }
                fechas.add(fecha);
                if ("X".equals(cierre)) {
                    diasBloqueados.add(fecha);
                }
            }

            if (mes == null || fechas.size() != mes.lengthOfMonth()
                    || fechas.stream().distinct().count() != mes.lengthOfMonth()
                    || !fechas.containsAll(mes.atDay(1).datesUntil(mes.plusMonths(1).atDay(1)).toList())) {
                throw solicitudInvalida("La plantilla debe incluir una única fila para cada día del mes.");
            }
            return new PlantillaMensual(mes, List.copyOf(diasBloqueados));
        } catch (IOException | EncryptedDocumentException | POIXMLException e) {
            throw solicitudInvalida("No se pudo leer el archivo .xlsx. Descarga una plantilla nueva y vuelve a intentarlo.");
        }
    }

    private void validarCabeceras(Row cabecera) {
        if (cabecera == null
                || !"Fecha".equals(texto(cabecera.getCell(0)))
                || !"Día".equals(texto(cabecera.getCell(1)))
                || !"Bloquear día completo (X)".equals(texto(cabecera.getCell(2)))) {
            throw solicitudInvalida("La plantilla no tiene las columnas esperadas.");
        }
    }

    private String texto(Cell celda) {
        if (celda == null || celda.getCellType() == CellType.BLANK) {
            return "";
        }
        if (celda.getCellType() != CellType.STRING) {
            throw solicitudInvalida("La plantilla contiene celdas con un formato no válido.");
        }
        return celda.getStringCellValue().trim();
    }

    private LocalDate parsearFecha(String valor) {
        try {
            return LocalDate.parse(valor);
        } catch (DateTimeException e) {
            throw solicitudInvalida("Las fechas deben conservar el formato AAAA-MM-DD de la plantilla.");
        }
    }

    private String obtenerNombreOriginal(String nombre) {
        String seguro = nombre == null ? "" : nombre.replace('\\', '/');
        int separador = seguro.lastIndexOf('/');
        seguro = separador < 0 ? seguro : seguro.substring(separador + 1);
        seguro = seguro.replaceAll("[\\p{Cntrl}]", "").trim();
        if (seguro.isBlank()) {
            throw solicitudInvalida("El archivo debe tener un nombre válido.");
        }
        return seguro.length() <= 255 ? seguro : seguro.substring(seguro.length() - 255);
    }

    private String sha256(byte[] contenido) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no está disponible en este entorno.", e);
        }
    }

    private CitasException solicitudInvalida(String mensaje) {
        return new CitasException(HttpStatus.BAD_REQUEST, mensaje);
    }

    private record PlantillaMensual(YearMonth mes, List<LocalDate> diasBloqueados) {
    }
}
