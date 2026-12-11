package by.forward.forward_system.core.jpa.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "reviews", schema = "forward_system")
public class ReviewEntity {
    // Reserved outcome in review_mark; unlike a grade, it is not shown as a mark.
    public static final String REJECTED_MARK = "REJECTED";

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "forward_system.id_seq")
    @Column(name = "id", nullable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private OrderEntity order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "attachment_id", nullable = false)
    private AttachmentEntity attachment;

    @Column(name = "review_message", length = 65536)
    private String reviewMessage;

    @Column(name = "review_verdict", length = 65536)
    private String reviewVerdict;

    @Column(name = "review_mark")
    private String reviewMark;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "review_file_id")
    private AttachmentEntity reviewAttachment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "additional_file_id")
    private AttachmentEntity additionalAttachment;

    @Column(name = "is_reviewed", nullable = false)
    private Boolean isReviewed = false;

    @Column(name = "is_accepted", nullable = false)
    private Boolean isAccepted = false;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    private UserEntity reviewedBy;

    @Column(name = "review_date")
    private LocalDateTime reviewDate;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public boolean isRejected() {
        return isRejectedMark(reviewMark);
    }

    public static boolean isRejectedMark(String mark) {
        return REJECTED_MARK.equals(mark);
    }

    public String getGrade() {
        return isRejected() ? null : reviewMark;
    }
}
