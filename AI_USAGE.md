# AI Usage

Briefly describe how you used AI (tools, prompts, code snippets, fixes). Be concise and honest (using AI is fine; it's just a tool; we want to know your method). If you did not use AI, state that here.

I used Claude to discuss the efficiency of using findAll() JPA query vs a specific JPA query regarding the max-loan cap. I also used Claude to reduce code duplication in error checks and fetching the book for the borrowBook, reserveBook and cancelReservation functions.

Assumptions:
I assumed that a book can not be deleted if it is borrowed. I attempted to update the business rule to not allow extending a loan by a negative number of days, however, the current tests allow negative days. I assumed that bookId and memberId must be unique. I assumed that a member can not be deleted if they have an active loan.