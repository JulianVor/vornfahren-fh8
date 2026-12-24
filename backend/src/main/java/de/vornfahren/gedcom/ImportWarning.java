package de.vornfahren.gedcom;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "import_warnings")
@Getter
@Setter
@NoArgsConstructor
public class ImportWarning {

    public enum Severity { INFO, WARNING, ERROR }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(nullable = false)
    private UUID importId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Severity severity;
    @Column(nullable = false, length = 60)
    private String code;
    @Column(nullable = false, columnDefinition = "text")
    private String message;
    private Integer lineNo;
    @Column(length = 60)
    private String recordXref;
    @Column(nullable = false)
    private int sortOrder;

    public ImportWarning(UUID importId, Severity severity, String code, String message, Integer lineNo, String xref, int order) {
        this.importId = importId;
        this.severity = severity;
        this.code = code;
        this.message = message;
        this.lineNo = lineNo;
        this.recordXref = xref;
        this.sortOrder = order;
    }
}
