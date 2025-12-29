package com.nortal.library.core;

import com.nortal.library.core.domain.Book;
import com.nortal.library.core.domain.Member;
import com.nortal.library.core.port.BookRepository;
import com.nortal.library.core.port.MemberRepository;
import java.time.LocalDate;
import java.util.*;

public class LibraryService {
  private static final int MAX_LOANS = 5;
  private static final int DEFAULT_LOAN_DAYS = 14;

  private final BookRepository bookRepository;
  private final MemberRepository memberRepository;

  public LibraryService(BookRepository bookRepository, MemberRepository memberRepository) {
    this.bookRepository = bookRepository;
    this.memberRepository = memberRepository;
  }

  public Result borrowBook(String bookId, String memberId) {
    BookValidationResult validatedResult = fetchAndValidateBookAndMember(bookId, memberId);
    if (validatedResult.failure != null) {
      return validatedResult.failure;
    }
    Book entity = validatedResult.book();
    if (Objects.equals(entity.getLoanedTo(), memberId)) {
      return Result.failure(Translations.ALREADY_LOANED.toString());
    }
    if (!entity.getReservationQueue().isEmpty()) {
      if (!Objects.equals(entity.getReservationQueue().getFirst(), memberId)) {
        return Result.failure(Translations.QUEUE_EXISTS.toString());
      }
      entity.getReservationQueue().removeFirst();
    }
    if (entity.getLoanedTo() != null) {
      return Result.failure(Translations.BOOK_UNAVAILABLE.toString());
    }
    return loanToMember(entity, memberId);
  }

  public ResultWithNext returnBook(String bookId, String memberId) {
    Optional<Book> book = bookRepository.findById(bookId);
    if (book.isEmpty()) {
      return ResultWithNext.failure();
    }

    Book entity = book.get();
    if (!Objects.equals(entity.getLoanedTo(), memberId)) {
      return ResultWithNext.failure();
    }
    entity.setLoanedTo(null);
    entity.setDueDate(null);
    String nextMember = assignNextBorrower(entity);
    bookRepository.save(entity);
    return ResultWithNext.success(nextMember);
  }

  private String assignNextBorrower(Book entity) {
    Iterator<String> it = entity.getReservationQueue().iterator();
    while (it.hasNext()) {
      String memberId = it.next();
      it.remove();
      if (tryAssignLoanToMember(entity, memberId)) {
        return memberId;
      }
    }
    return null;
  }

  private boolean tryAssignLoanToMember(Book book, String memberId) {
    if (!memberRepository.existsById(memberId)) {
      return false;
    }
    if (!canMemberBorrow(memberId)) {
      return false;
    }
    book.setLoanedTo(memberId);
    book.setDueDate(LocalDate.now().plusDays(DEFAULT_LOAN_DAYS));
    return true;
  }

  public Result reserveBook(String bookId, String memberId) {
    BookValidationResult validatedResult = fetchAndValidateBookAndMember(bookId, memberId);
    if (validatedResult.failure != null) {
      return validatedResult.failure;
    }
    Book entity = validatedResult.book();
    if (entity.getReservationQueue().contains(memberId)) {
      return Result.failure(Translations.ALREADY_RESERVED.toString());
    }
    if (Objects.equals(entity.getLoanedTo(), memberId)) {
      return Result.failure(Translations.ALREADY_LOANED.toString());
    }
    if (entity.getLoanedTo() == null && entity.getReservationQueue().isEmpty()) {
      return loanToMember(entity, memberId);
    }
    entity.getReservationQueue().add(memberId);
    bookRepository.save(entity);
    return Result.success();
  }

  public Result cancelReservation(String bookId, String memberId) {
    BookValidationResult validatedResult = fetchAndValidateBookAndMember(bookId, memberId);
    if (validatedResult.failure != null) {
      return validatedResult.failure;
    }
    Book entity = validatedResult.book();
    boolean removed = entity.getReservationQueue().remove(memberId);
    if (!removed) {
      return Result.failure(Translations.NOT_RESERVED.toString());
    }
    bookRepository.save(entity);
    return Result.success();
  }

  public boolean canMemberBorrow(String memberId) {
    return bookRepository.countByLoanedTo(memberId) < MAX_LOANS;
  }

  public List<Book> searchBooks(String titleContains, Boolean availableOnly, String loanedTo) {
    return bookRepository.findAll().stream()
        .filter(
            b ->
                titleContains == null
                    || b.getTitle().toLowerCase().contains(titleContains.toLowerCase()))
        .filter(b -> loanedTo == null || loanedTo.equals(b.getLoanedTo()))
        .filter(
            b ->
                availableOnly == null
                    || (availableOnly ? b.getLoanedTo() == null : b.getLoanedTo() != null))
        .toList();
  }

  public List<Book> overdueBooks(LocalDate today) {
    return bookRepository.findAll().stream()
        .filter(b -> b.getLoanedTo() != null)
        .filter(b -> b.getDueDate() != null && b.getDueDate().isBefore(today))
        .toList();
  }

  public Result extendLoan(String bookId, int days) {
    if (days == 0) {
      return Result.failure(Translations.INVALID_EXTENSION.toString());
    }
    Optional<Book> book = bookRepository.findById(bookId);
    if (book.isEmpty()) {
      return Result.failure(Translations.BOOK_NOT_FOUND.toString());
    }
    Book entity = book.get();
    if (entity.getLoanedTo() == null) {
      return Result.failure(Translations.NOT_LOANED.toString());
    }
    LocalDate baseDate =
        entity.getDueDate() == null
            ? LocalDate.now().plusDays(DEFAULT_LOAN_DAYS)
            : entity.getDueDate();
    entity.setDueDate(baseDate.plusDays(days));
    bookRepository.save(entity);
    return Result.success();
  }

  public MemberSummary memberSummary(String memberId) {
    if (!memberRepository.existsById(memberId)) {
      return new MemberSummary(
          false, Translations.MEMBER_NOT_FOUND.toString(), List.of(), List.of());
    }
    List<Book> loans = bookRepository.findByLoanedTo(memberId);
    List<Book> reservedBooks = bookRepository.findByReservationQueueContaining(memberId);
    List<ReservationPosition> reservations =
        reservedBooks.stream()
            .map(
                book ->
                    new ReservationPosition(
                        book.getId(), book.getReservationQueue().indexOf(memberId)))
            .toList();
    return new MemberSummary(true, null, loans, reservations);
  }

  public Optional<Book> findBook(String id) {
    return bookRepository.findById(id);
  }

  public List<Book> allBooks() {
    return bookRepository.findAll();
  }

  public List<Member> allMembers() {
    return memberRepository.findAll();
  }

  public Result createBook(String id, String title) {
    if (id == null || title == null || bookRepository.existsById(id)) {
      return Result.failure(Translations.INVALID_REQUEST.toString());
    }
    bookRepository.save(new Book(id, title));
    return Result.success();
  }

  public Result updateBook(String id, String title) {
    Optional<Book> existing = bookRepository.findById(id);
    if (existing.isEmpty()) {
      return Result.failure(Translations.BOOK_NOT_FOUND.toString());
    }
    if (title == null) {
      return Result.failure(Translations.INVALID_REQUEST.toString());
    }
    Book book = existing.get();
    book.setTitle(title);
    bookRepository.save(book);
    return Result.success();
  }

  public Result deleteBook(String id) {
    Optional<Book> existing = bookRepository.findById(id);
    if (existing.isEmpty()) {
      return Result.failure(Translations.BOOK_NOT_FOUND.toString());
    }
    Book book = existing.get();
    if (book.getLoanedTo() != null) {
      return Result.failure(Translations.BOOK_IN_USE.toString());
    }
    bookRepository.delete(book);
    return Result.success();
  }

  public Result createMember(String id, String name) {
    if (id == null || name == null || memberRepository.existsById(id)) {
      return Result.failure(Translations.INVALID_REQUEST.toString());
    }
    memberRepository.save(new Member(id, name));
    return Result.success();
  }

  public Result updateMember(String id, String name) {
    Optional<Member> existing = memberRepository.findById(id);
    if (existing.isEmpty()) {
      return Result.failure(Translations.MEMBER_NOT_FOUND.toString());
    }
    if (name == null) {
      return Result.failure(Translations.INVALID_REQUEST.toString());
    }
    Member member = existing.get();
    member.setName(name);
    memberRepository.save(member);
    return Result.success();
  }

  public Result deleteMember(String id) {
    Optional<Member> existing = memberRepository.findById(id);
    if (existing.isEmpty()) {
      return Result.failure(Translations.MEMBER_NOT_FOUND.toString());
    }
    if (bookRepository.countByLoanedTo(id) > 0) {
      return Result.failure(Translations.MEMBER_HAS_LOANS.toString());
    }
    for (Book book : bookRepository.findByReservationQueueContaining(id)) {
      book.getReservationQueue().remove(id);
      bookRepository.save(book);
    }
    memberRepository.delete(existing.get());
    return Result.success();
  }

  private BookValidationResult fetchAndValidateBookAndMember(String bookId, String memberId) {
    Optional<Book> book = bookRepository.findById(bookId);
    if (book.isEmpty()) {
      return BookValidationResult.failure(Translations.BOOK_NOT_FOUND.toString());
    }
    if (!memberRepository.existsById(memberId)) {
      return BookValidationResult.failure(Translations.MEMBER_NOT_FOUND.toString());
    }
    return BookValidationResult.success(book.get());
  }

  private Result loanToMember(Book book, String memberId) {
    if (!canMemberBorrow(memberId)) {
      return Result.failure(Translations.BORROW_LIMIT.toString());
    }
    book.setLoanedTo(memberId);
    book.setDueDate(LocalDate.now().plusDays(DEFAULT_LOAN_DAYS));
    bookRepository.save(book);
    return Result.success();
  }

  public record Result(boolean ok, String reason) {
    public static Result success() {
      return new Result(true, null);
    }

    public static Result failure(String reason) {
      return new Result(false, reason);
    }
  }

  public record ResultWithNext(boolean ok, String nextMemberId) {
    public static ResultWithNext success(String nextMemberId) {
      return new ResultWithNext(true, nextMemberId);
    }

    public static ResultWithNext failure() {
      return new ResultWithNext(false, null);
    }
  }

  public record MemberSummary(
      boolean ok, String reason, List<Book> loans, List<ReservationPosition> reservations) {}

  public record ReservationPosition(String bookId, int position) {}

  public enum Translations {
    BOOK_NOT_FOUND,
    MEMBER_NOT_FOUND,
    ALREADY_LOANED,
    QUEUE_EXISTS,
    BOOK_UNAVAILABLE,
    BORROW_LIMIT,
    ALREADY_RESERVED,
    NOT_RESERVED,
    INVALID_EXTENSION,
    NOT_LOANED,
    INVALID_REQUEST,
    BOOK_IN_USE,
    MEMBER_HAS_LOANS
  }

  private record BookValidationResult(Book book, Result failure) {
    static BookValidationResult success(Book book) {
      return new BookValidationResult(book, null);
    }

    static BookValidationResult failure(String reason) {
      return new BookValidationResult(null, Result.failure(reason));
    }
  }
}
