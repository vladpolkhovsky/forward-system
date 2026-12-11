package by.forward.forward_system.core.web.mvc;

import by.forward.forward_system.core.dto.ui.AuthorUiDto;
import by.forward.forward_system.core.dto.ui.OrderUiDto;
import by.forward.forward_system.core.dto.ui.ReviewDto;
import by.forward.forward_system.core.dto.ui.UserSelectionUiDto;
import by.forward.forward_system.core.enums.OrderStatus;
import by.forward.forward_system.core.jpa.model.*;
import by.forward.forward_system.core.jpa.repository.ForwardOrderReviewRequestRepository;
import by.forward.forward_system.core.jpa.repository.ReviewRepository;
import by.forward.forward_system.core.jpa.repository.projections.ChatAttachmentProjectionDto;
import by.forward.forward_system.core.jpa.repository.projections.ReviewProjectionDto;
import by.forward.forward_system.core.jpa.repository.projections.SimpleOrderProjection;
import by.forward.forward_system.core.services.core.AttachmentService;
import by.forward.forward_system.core.services.core.OrderService;
import by.forward.forward_system.core.services.core.ReviewService;
import by.forward.forward_system.core.services.ui.AuthorUiService;
import by.forward.forward_system.core.services.ui.OrderUiService;
import by.forward.forward_system.core.services.ui.UserUiService;
import lombok.AllArgsConstructor;
import lombok.SneakyThrows;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.RedirectView;

import java.util.*;
import java.util.stream.IntStream;

@Controller
@AllArgsConstructor
public class ReviewController {

    private final UserUiService userUiService;
    private final AuthorUiService authorUiService;
    private final OrderUiService orderUiService;
    private final ReviewRepository reviewRepository;
    private final ReviewService reviewService;
    private final OrderService orderService;
    private final AttachmentService attachmentService;
    private final ForwardOrderReviewRequestRepository forwardOrderReviewRequestRepository;

    @ExceptionHandler(ResponseStatusException.class)
    public ModelAndView handleReviewError(ResponseStatusException exception) {
        ModelAndView view = new ModelAndView("error");
        view.setStatus(exception.getStatusCode());
        view.addObject("code", exception.getStatusCode().value());
        view.addObject("message", exception.getReason());
        return view;
    }

    @GetMapping(value = "/review-order")
    public String reviewSelector(Model model) {
        List<SimpleOrderProjection> allOrdersInStatus = orderUiService.findAllOrdersInStatusProjection(Arrays.asList(
            OrderStatus.IN_PROGRESS.getName(),
            OrderStatus.FINALIZATION.getName())
        );

        model.addAttribute("menuName", "Выберите заказ, который хотите отправить на рассмотрение эксперта");
        model.addAttribute("userShort", userUiService.getCurrentUser());
        model.addAttribute("orders", allOrdersInStatus);

        return "main/expert-review-order-selector";
    }

    @GetMapping(value = "/edit-review-order")
    public String editReviewSelector(Model model, @RequestParam(value = "page", required = false, defaultValue = "1") int page) {

        int pageCount = reviewService.getNotReviewedPageCount();
        page = Math.max(Math.min(pageCount, page), 1);
        List<Integer> pages = IntStream.range(1, pageCount + 1).boxed().toList();

        List<ReviewProjectionDto> notReviewed = reviewService.getNotReviewed(page);

        model.addAttribute("menuName", "Выберите запрос, который хотите редактировать и отправить на рассмотрение эксперта");
        model.addAttribute("userShort", userUiService.getCurrentUser());
        model.addAttribute("reviews", notReviewed);
        model.addAttribute("showPages", true);
        model.addAttribute("page", page);
        model.addAttribute("pages", pages);

        return "main/expert-review-edit-order-selector";
    }

    @GetMapping(value = "/expert-review-order/{orderId}")
    public String expertReviewOrder(Model model,
                                    @PathVariable Long orderId,
                                    @RequestParam(value = "forwardOrderReviewRequestId", required = false) Long forwardOrderReviewRequestId,
                                    @RequestParam(value = "fileId", required = false) Long fileId) {
        userUiService.checkAccessManager();

        OrderUiDto order = orderUiService.getOrder(orderId);
        ForwardOrderReviewRequestEntity forwardRequest = forwardOrderReviewRequestId == null ? null :
            forwardOrderReviewRequestRepository.findById(forwardOrderReviewRequestId)
                .filter(request -> orderId.equals(request.getForwardOrder().getOrder().getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Запрос на проверку не найден"));
        Long rejectedExpertId = Optional.ofNullable(forwardRequest).map(ForwardOrderReviewRequestEntity::getReview)
            .filter(ReviewEntity::isRejected).map(ReviewEntity::getReviewedBy).map(UserEntity::getId).orElse(null);

        List<ChatAttachmentProjectionDto> chatAttachments = orderUiService.getOrderMainChatAttachments(orderId).stream()
            .map(t -> new ChatAttachmentProjectionDto(
                "Если где-то увидели это сообщение, то сообщите админу!!!",
                Optional.ofNullable(t.getUsername()).orElse("Анонимный пользователь"),
                t.getAttachmentFileId(),
                t.getAttachmentFilename(),
                t.getAttachmentTime(),
                Objects.equals(fileId, t.getAttachmentFileId())
            ))
            .toList();

        List<AuthorUiDto> authors = authorUiService.getAllAuthorsFast().stream()
            .filter(AuthorUiDto::getIsAuthor)
            .filter(author -> !author.getId().equals(rejectedExpertId))
            .toList();

        List<UserSelectionUiDto> selection = authors.stream()
            .map(t -> new UserSelectionUiDto(t.getId(), t.getFio(), t.getUsername(), false))
            .sorted(Comparator.comparing(UserSelectionUiDto::getUsername))
            .toList();

        Optional<UserSelectionUiDto> first = selection.stream().findFirst();
        first.ifPresent(userSelectionUiDto -> userSelectionUiDto.setChecked(true));

        boolean isOkStatus = Arrays.asList(OrderStatus.IN_PROGRESS, OrderStatus.FINALIZATION)
            .contains(OrderStatus.byName(order.getOrderStatus()));

        String messageText = null;
        if (forwardRequest != null) {
            messageText = """
                Прошу проверить работу автора %s по ТЗ %s.
                При создании запроса на проверку автор указал следующее сообщение:
                ---
                %s
                ---
                """.formatted(forwardRequest.getRequestByUser().getUsername(), order.getTechNumber(), forwardRequest.getNote());
        }

        String techNumber = order.getTechNumber().toString();

        model.addAttribute("experts", selection);

        model.addAttribute("menuName", "Выберите сообщение, которое хотите отправить на рассмотрение эксперта");
        model.addAttribute("userShort", userUiService.getCurrentUser());
        model.addAttribute("orderId", orderId);
        model.addAttribute("files", chatAttachments);
        model.addAttribute("isOkStatus", isOkStatus);
        model.addAttribute("techNumber", techNumber);
        model.addAttribute("forwardOrderReviewRequestId", forwardOrderReviewRequestId);
        model.addAttribute("messageText", messageText);

        return "main/expert-review-order";
    }

    @GetMapping(value = "/expert-review-requests")
    public String expertReviewRequests(Model model) {
        List<ReviewProjectionDto> notReviewedByUser = reviewService.getNotReviewedByUser(userUiService.getCurrentUserId());
        List<ReviewProjectionDto> reviewedByUser = reviewService.getReviewedByUser(userUiService.getCurrentUserId());

        model.addAttribute("menuName", "Выберите заказ, который хотите проверить");
        model.addAttribute("userShort", userUiService.getCurrentUser());
        model.addAttribute("reviews", notReviewedByUser);
        model.addAttribute("oldReviews", reviewedByUser);

        return "main/expert-review-requests";
    }

    @GetMapping(value = "/expert-review-order-answer/{orderId}/{reviewId}")
    public String expertAnswer(Model model, @PathVariable Long orderId, @PathVariable Long reviewId) {
        ReviewDto reviewById = getReviewForAnswer(orderId, reviewId);
        List<ReviewDto> olderReviews = reviewService.getOlderReviews(orderId);

        model.addAttribute("menuName", "Проверьте работу и напишите вердикт.");
        model.addAttribute("olderReviews", olderReviews);
        model.addAttribute("userShort", userUiService.getCurrentUser());
        model.addAttribute("review", reviewById);
        model.addAttribute("additionalFile", reviewById.getAdditionalAttachmentId());
        model.addAttribute("orderId", orderId);
        model.addAttribute("maxRejectionReasonLength", ReviewService.MAX_REJECTION_REASON_LENGTH);

        return "main/expert-review-order-answer";
    }

    @SneakyThrows
    @PostMapping(value = "/expert-review-order-answer/{orderId}/{reviewId}")
    @Transactional
    public RedirectView expertAnswer(@PathVariable Long orderId,
                                     @PathVariable Long reviewId,
                                     @RequestParam("verdict") String verdict,
                                     @RequestParam("verdict-mark") String verdictMark,
                                     @RequestParam("verdict-file") MultipartFile file) {

        ReviewDto review = getReviewForAnswer(orderId, reviewId);
        AttachmentEntity attachmentEntity = attachmentService.saveAttachment(file.getOriginalFilename(), file.getBytes());

        reviewService.saveVerdict(orderId, reviewId, review.getReviewedByUserId(), verdict, verdictMark, attachmentEntity.getId());

        orderService.notifyVerdictSaved(orderId);

        Optional<ForwardOrderReviewRequestEntity> forwardOrderReviewRequest = forwardOrderReviewRequestRepository.findFirstByReview_Id(reviewId);

        Long chatId = forwardOrderReviewRequest.map(ForwardOrderReviewRequestEntity::getForwardOrder)
            .map(ForwardOrderEntity::getChat)
            .map(ChatEntity::getId)
            .orElse(orderService.getOrderMainChat(orderId));

        reviewService.notifyThatRequestApproved(chatId, reviewId);

        orderService.changeStatus(orderId, OrderStatus.FINALIZATION);

        return new RedirectView("/main");
    }

    @PostMapping("/expert-review-order-reject/{orderId}/{reviewId}")
    public RedirectView rejectReview(@PathVariable Long orderId,
                                     @PathVariable Long reviewId,
                                     @RequestParam("reason") String reason) {
        reviewService.rejectReview(orderId, reviewId, userUiService.getCurrentUserId(), reason);
        return new RedirectView("/expert-review-requests");
    }

    private ReviewDto getReviewForAnswer(Long orderId, Long reviewId) {
        ReviewDto review = reviewService.getReviewById(reviewId);
        if (!orderId.equals(review.getOrderId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Запрос на проверку не найден");
        }
        if (!userUiService.getCurrentUserId().equals(review.getReviewedByUserId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Запрос назначен другому эксперту");
        }
        if (review.getIsReviewed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Запрос на проверку уже закрыт");
        }
        return review;
    }

    @GetMapping(value = "/edit-review-order/{orderId}/{reviewId}")
    public String expertReviewOrder(Model model, @PathVariable Long orderId, @PathVariable Long reviewId) {
        OrderUiDto order = orderUiService.getOrder(orderId);

        ReviewEntity reviewEntity = reviewRepository.findById(reviewId).orElseThrow(() -> new RuntimeException("Not fount"));

        Long additionalFileId = reviewEntity.getAdditionalAttachment() == null ? null : reviewEntity.getAdditionalAttachment().getId();

        List<ChatAttachmentProjectionDto> chatAttachments = orderUiService.getOrderMainChatAttachments(orderId).stream()
            .map(t -> new ChatAttachmentProjectionDto(
                "ФИО",
                Optional.ofNullable(t.getUsername()).orElse("Система / Заказчик"),
                t.getAttachmentFileId(),
                t.getAttachmentFilename(),
                t.getAttachmentTime(),
                t.getAttachmentFileId().equals(reviewEntity.getAttachment().getId())
            ))
            .toList();

        List<AuthorUiDto> authors = authorUiService.getAllAuthorsFast().stream().filter(AuthorUiDto::getIsAuthor).toList();
        List<UserSelectionUiDto> selection = authors.stream()
            .map(t -> new UserSelectionUiDto(t.getId(), t.getFio(), t.getUsername(), reviewEntity.getReviewedBy().getId().equals(t.getId())))
            .sorted(Comparator.comparing(UserSelectionUiDto::getUsername))
            .toList();

        model.addAttribute("experts", selection);

        boolean isOkStatus = Arrays.asList(OrderStatus.IN_PROGRESS, OrderStatus.FINALIZATION)
            .contains(OrderStatus.byName(order.getOrderStatus()));

        String techNumber = order.getTechNumber().toString();

        model.addAttribute("menuName", "Выберите сообщение, которое хотите отправить на рассмотрение эксперта");
        model.addAttribute("userShort", userUiService.getCurrentUser());
        model.addAttribute("orderId", orderId);
        model.addAttribute("reviewId", reviewId);
        model.addAttribute("hasFile", additionalFileId != null);
        model.addAttribute("additionalFileId", additionalFileId);
        model.addAttribute("messageText", reviewEntity.getReviewMessage());
        model.addAttribute("files", chatAttachments);
        model.addAttribute("isOkStatus", isOkStatus);
        model.addAttribute("techNumber", techNumber);

        return "main/expert-review-order";
    }

    @Deprecated
    @GetMapping(value = "/review-order-answers")
    public String reviewOrderAnswers(Model model,
                                     @RequestParam(value = "page", required = false, defaultValue = "1") int page,
                                     @RequestParam(value = "techNumber", required = false) String techNumber) {

        int pageCount = reviewService.getReviewsPageCount();
        page = Math.max(Math.min(pageCount, page), 1);
        List<Integer> pages = IntStream.range(1, pageCount + 1).boxed().toList();

        List<ReviewProjectionDto> all = List.of();
        if (techNumber != null) {
            all = reviewService.getAllReviews(techNumber);
        } else {
            all = reviewService.getAllReviews(page);
        }

        model.addAttribute("menuName", "Выберите заказ, который хотите посмотреть");
        model.addAttribute("userShort", userUiService.getCurrentUser());
        model.addAttribute("reviews", all);
        model.addAttribute("showPages", true);
        model.addAttribute("page", page);
        model.addAttribute("pages", pages);

        return "main/expert-review-view-selector";
    }

    @GetMapping(value = "/review/manager-list-view")
    public String getReviewManagerListView(Model model) {
        model.addAttribute("userShort", userUiService.getCurrentUser());
        return "main/review/manager-list-view";
    }

    @GetMapping(value = "/expert-review-order-view/{orderId}/{reviewId}")
    public String expertReviewOrderView(Model model, @PathVariable Long orderId, @PathVariable Long reviewId) {
        OrderUiDto order = orderUiService.getOrder(orderId);

        ReviewDto reviewById = reviewService.getReviewById(reviewId);

        List<ReviewDto> olderReviews = reviewService.getOlderReviews(orderId).stream()
            .filter(t -> !t.getId().equals(reviewId))
            .toList();

        model.addAttribute("isManager", userUiService.isCurrentUserAdmin() || userUiService.isCurrentUserManager());
        model.addAttribute("expertUsername", reviewById.getExpertUsername());
        model.addAttribute("menuName", "Вердикт проверки.");
        model.addAttribute("userShort", userUiService.getCurrentUser());
        model.addAttribute("olderReviews", olderReviews);
        model.addAttribute("additionalFileId", reviewById.getAdditionalAttachmentId());
        model.addAttribute("review", reviewById);
        model.addAttribute("techNumber", order.getTechNumber());
        model.addAttribute("orderId", order.getId());

        return "main/expert-review-order-view";
    }

    @SneakyThrows
    @PostMapping(value = "/expert-review-order/{orderId}")
    @Transactional
    public RedirectView expertReviewOrder(@PathVariable Long orderId,
                                          @RequestParam(value = "reviewId", required = false) String reviewId,
                                          @RequestParam(value = "forward-order-review-request-id", required = false) Long forwardOrderReviewRequestId,
                                          @RequestParam("expertId") Long expertId,
                                          @RequestParam("attachmentId") Long attachmentId,
                                          @RequestParam("reviewText") String messageText,
                                          @RequestParam(value = "additionalFile", required = false) MultipartFile additionalFile) {
        userUiService.checkAccessManager();

        ForwardOrderReviewRequestEntity forwardRequest = null;
        if (reviewId == null && forwardOrderReviewRequestId != null) {
            forwardRequest = forwardOrderReviewRequestRepository.findByIdForUpdate(forwardOrderReviewRequestId)
                .filter(request -> orderId.equals(request.getForwardOrder().getOrder().getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Запрос на проверку не найден"));
            ReviewEntity previousReview = forwardRequest.getReview();
            if (previousReview != null && !previousReview.isRejected()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Запрос на проверку данного файла уже существует");
            }
            if (previousReview != null && expertId.equals(previousReview.getReviewedBy().getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Выберите другого эксперта");
            }
        }

        AttachmentEntity additionalAttachment = null;

        if (additionalFile != null && StringUtils.isNotBlank(additionalFile.getOriginalFilename()) && additionalFile.getBytes().length > 0) {
            additionalAttachment = attachmentService.saveAttachment(additionalFile.getOriginalFilename(), additionalFile.getBytes());
        }

        if (reviewId == null) {
            ReviewEntity reviewEntity = reviewService.saveNewReviewRequest(orderId, expertId, attachmentId, messageText, additionalAttachment);

            if (forwardRequest != null) {
                forwardRequest.setDone(true);
                forwardRequest.setReview(reviewEntity);

                return new RedirectView("/forward/main?forwardOrderId=%d&chatId=%d#main-view"
                    .formatted(forwardRequest.getForwardOrder().getId(), forwardRequest.getForwardOrder().getChat().getId()));
            }

            orderService.changeStatus(orderId, OrderStatus.REVIEW);
        } else {
            reviewService.updateReviewRequest(orderId, expertId, Long.parseLong(reviewId), attachmentId, messageText, additionalAttachment);
        }

        return new RedirectView("/main");
    }

    @GetMapping(value = "/review-order-answers-accept/{orderId}/{reviewId}")
    public RedirectView reviewOrderAnswers(@PathVariable Long orderId,
                                           @PathVariable Long reviewId,
                                           @RequestParam(value = "verdict") Boolean verdict,
                                           @RequestParam(value = "send-to-chat", defaultValue = "false") Boolean sendToChat) {
        reviewService.acceptReview(orderId, reviewId, verdict, sendToChat);
        return new RedirectView("/main");
    }

}
