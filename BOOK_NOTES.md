# Book notes between Readwing and Sir Knote

Each book has one linked Sir Knote note. The first comment or explicit Open creates it automatically; users do not name a note or choose a sync target before writing. The book menu in the overview and Notes in the reading wheel can open the linked note or link an existing text note. Linking keeps existing content and moves the current book's comments into the selected note; the previous note remains as an unlinked copy. Notes attached to other books and checklist/shopping/storage/system lists are excluded from selection.

## Reading interaction

A normal tap opens the existing wheel. Hold text to select it and drag the selection handles to extend it. The contextual actions are **Add note** (note icon) and **Copy**. Adding a note retains the selected quote, its text range, section, page at capture and book percentage, creates a blank comment and focuses writing. Incomplete comments and every keystroke are saved. Closing the comment keeps it; Delete removes it. Undo/Redo appears beside an edited comment, including in the book-note list. Nearby typing coalesces into one edit; a replacement remains independently recoverable. History retains up to 80 local changes per comment for this app process. Undo changes only text, preserving the current quote, passage identity and recalculated page reference. A different incoming Sir Knote text clears stale history. On reconnect, queued recovery chains are checked against the latest remote text; stale recovery yields to that text or deletion. The version-1 companion protocol does not provide an atomic compare-and-write, so a simultaneous companion write between the check and apply remains a protocol limitation.

Saved comments appear as faint highlights, with readable publication text. Tap a highlight to open its comment and type to edit it. A note icon at the left of the comment opens the corresponding book note in Sir Knote. Notes in the wheel contains a per-book **Show comments** switch; hiding comments does not delete them. The same wheel panel lists comments and permits direct edits and passage jumps.

Sir Knote shows a Book notes list: the page number is the prominent, tappable reference at the left, percentage is below it in the same column, the quoted passage is smaller and italic, and the thought uses the regular editable text line. Tapping the reference opens that exact book and text anchor in Readwing. Titles, tags, colour and pinned state remain Sir Knote metadata.

EPUB pagination reflows with text size. Readwing measures every spine section with the same WebView, viewport and font settings as the reading page. References use the accumulated **whole-book page**, including front matter. Totals are cached by book content, viewport, font settings and WebView version. An initial count runs without moving the visible reader; the page control explains that counting is in progress rather than showing a section page as a book page.

Older EPUB notes are upgraded automatically from their saved section/text anchors when that book is opened. The comment, quotation and passage anchor are preserved. Resizing text or changing the font recalculates the references. Notes, reading progress, Chapters percentages and percentage jumps use the measured full-book page count once ready; the older section estimate is retained only until counting finishes. A pending reference appears as an ellipsis in Sir Knote and remains tappable to open the book for counting. PDF page references use document pages, and selections retain page-space endpoints so zoom and pan do not move their anchors. PDF selection requires Android 15 or newer and selectable embedded text; scanned pages need OCR, which is outside this feature. EPUB native selection works on all supported Android versions. Changing an EPUB's actual text can invalidate an old quote; mismatched ranges are not highlighted over unrelated text.

## Persistence and connection

The existing signed Android provider exposes a separate version-1 book-notes interface. Book identity maps to one note identity in a unique SQLite link table. Comments have independent IDs, so repeated quotes remain independent comments. Note renaming and retagging do not affect the link. No new network permission, account, server or background service is used.

Readwing saves a local comment cache and outgoing operations before requesting IPC. Each operation has an identity; Sir Knote commits the merge and its replay receipt in the same transaction. Only edited fields apply; concurrent additions survive, and stale edits do not revive deleted comments. Observers update an open editor; resume and contextual Retry reconnect. An unavailable Sir Knote leaves editable local comments and a durable queue. Clearing Readwing data removes its local cache/queue; clearing Sir Knote removes its master database. Provider authentication retains the existing signing-certificate checks.

## Future selection action

**Translate** will be added beside Copy and Add note in a later pass. It is intentionally not implemented or shown as a disabled action now. The future action should use the selected text and retain the reading position and selection context.

## Section navigation

Chapters reads EPUB 3 table-of-contents navigation labels, with EPUB 2 NCX as a fallback, before using document headings or HTML titles. Headings that merely repeat the publication title do not take precedence over a more specific heading. Compact rows show the chapter title first, followed by its whole-book start page (for example `p.93`) and the starting percentage in two small right-hand columns. The current section remains selected and visible after navigation. The page field navigates across the entire book, including section boundaries.
