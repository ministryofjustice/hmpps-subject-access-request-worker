# Splitting large SAR reports for redaction

**Recommendation:** generate size-limited PDFs as the data is rendered and scan each closed volume with ClamAV in the SAR namespace. Merge only if the combined report is below an agreed threshold; scan the merged file before release. Otherwise deliver the clean volumes in order, without building a master PDF. A report that already fits in one volume needs no merge. **100 MB is the example report size, not an agreed threshold.**

## Run the local POC

`pdfVolumePoc` accepts a **new** output directory, the maximum intermediate part size in bytes, the exclusive final merge threshold in bytes, and rendered service/attachment PDFs in report order. It runs from the test classpath without starting Spring, contacting upstream services or uploading anything. The two commands below use the same 116 MB of fixture inputs:

```bash
fixture=src/test/resources/integration-tests/reference-pdfs/itext/create-and-vary-a-licence-api-attachments-reference.pdf
inputs="$fixture $fixture $fixture $fixture $fixture $fixture $fixture $fixture $fixture"
./gradlew -q pdfVolumePoc --args="build/poc-parts 40000000 40000000 $inputs"
./gradlew -q pdfVolumePoc --args="build/poc-merged 40000000 130000000 $inputs"
```

The first command produced **three 38,657,381-byte parts** (114 pages each), with no master PDF. The second produced **one 115,975,436-byte `report.pdf`** (342 pages). The 130 MB merge threshold deliberately permits a larger final file than the intermediate parts to exercise that branch. If the redaction tool has a 40 MB hard cap, neither limit should exceed 40,000,000 bytes. Choose a fresh output path for each run.

The POC groups whole inputs when possible and tries consecutive page ranges when one PDF is too large. Candidate files have a byte-limited writer, including PDF closing data. If a candidate does not fit, the assembler retries smaller ranges; if a single page cannot fit, the run fails without publishing an output directory. Multiple chunks merge only if **both** their total measured size **and** the final PDF size are strictly below the merge threshold. The output contains either the merged file or the ordered parts, not both.

Scanning is **off by default** for local fixtures. Prefix `--args`'s value with `--scan ` to run `clamdscan --fdpass` on each closed part and again on a merged output. This requires a configured local `clamd` Unix socket, current signatures and `clamdscan` on `PATH`; a missing scanner or non-zero exit fails the run without releasing any parts. Only use synthetic fixtures for unscanned demos. This POC starts from rendered PDFs: it does not scan original attachments, add covers, provision ClamAV, or implement SAR storage/publication. Those remain integration work.

## Where to split

The worker already does most of the preparation. [`pdf/v2/PdfService`](../../src/main/kotlin/uk/gov/justice/digital/hmpps/subjectaccessrequestworker/services/pdf/v2/PdfService.kt) writes one data PDF per selected service and, when needed, a separate attachments PDF. It merges these in service order into `reportBody.pdf`, then merges that with the internal cover and rear page into `report.pdf`. Both those pages currently print the total for the **whole** report.

| Approach | What changes | Trade-off |
| --- | --- | --- |
| Generate the full report, then split | Copy page ranges from `report.pdf` using iText. Record service and attachment ranges during generation if cuts must respect them. | Least change for fixed page cuts. If the full body or final merge exhausts heap, temporary disk or processing time, **there is no finished PDF to split**. Suitable only when whole-report generation is known to fit the worker's resources. |
| Assemble volumes after rendering all partials | Replace the two whole-report merges with a planner and a `PdfMerger` writer that accepts `(source file, first page, last page)`. Leave rendering unchanged. | Avoids a master PDF and allows planning with all service boundaries known. Still stages every partial, including one potentially very large attachments PDF per service, before writing the first volume. |
| Create a volume when it reaches a size threshold (recommended) | Feed rendered sections to a volume writer in report order. Close and verify the current volume at rollover, then continue with the next section in a new volume. | The first volume can be closed before the last service renders. Requires smaller attachment partials and a way to retry the current cut; a counter on an open PDF writer is not a hard file-size guarantee. |

## How size-triggered rollover would work

1. Feed the writer one service's data followed by its numbered attachments. For MPA, render attachments individually rather than waiting for the whole service attachments PDF. Use consecutive page ranges if a rendered unit is itself too large. This bounds **assembly**, not upstream rendering: if a single HTML document or attachment cannot itself be rendered, that renderer needs a separate change.
2. Set a **soft chunk target** below the agreed **hard delivery limit in bytes**, leaving room for covers and PDF closing data. Use rendered partial sizes to choose when to close a chunk, then measure it with its required markings. If it exceeds the hard limit, rebuild just this chunk at the previous fitting service, attachment or page boundary and carry the remaining pages forward. Do not cut a PDF byte stream mid-page.
3. Flush and check the last non-empty volume at end of input; an exact-threshold finish must not create an empty part. Keep verified volumes private until the complete set is ready. Local disk is only released early if verified parts are staged durably and their temporary files are removed; keeping every finished part on disk still costs roughly the total output size.

### When to merge the chunks

The **merge threshold** answers a different question from the chunk target: is it worth producing one download? Set it no higher than the hard delivery limit and within the worker's safe merge capacity. Make the decision before publishing anything; private staging can proceed as each part is scanned:

- **One chunk:** deliver it in the usual single-report format; do not copy it into another PDF.
- **Multiple chunks, estimated combined size below the merge threshold:** attempt one size-limited merge in source order. Use the content pages and one set of report covers and totals, not each chunk's continuation covers. Keep the verified chunks until the candidate closes and its actual byte size is confirmed below the threshold.
- **Estimate at or above the threshold:** skip the merge entirely. If an eligible merge reaches the threshold while writing or on close, discard only that candidate and deliver the verified chunks instead. Other errors, such as unreadable input, are not evidence of a size overflow and should be reported.

For example, with an illustrative 40 MB merge threshold, two chunks of 12 MB and 15 MB are worth a merge attempt; three chunks of about 38 MB each are not. Summing closed chunk sizes and allowing for the final covers is a screening estimate, not proof of the merged size. A conservative estimate may leave a borderline report multipart; that is preferable to building an oversized master just to measure it.

## Evidence: a 113 MB report

A local trial used Java 25 and the worker's iText 9.8.2, with no subject data. The input was 40 one-page “No Data” service PDFs, one service index page, and one attachments PDF containing 12 three-page attachments. Each attachment page contained a distinct, seeded 1024 x 1024 RGB image. The 77 input pages merged to **113,323,207 bytes** before covers.

Using an illustrative **40,000,000-byte** limit, the first volume with five attachments and a part cover was 47,229,082 bytes. Moving one whole attachment to the next volume brought it under the limit. Copying the same ranges from the master and directly from the partials gave the following results for both routes:

| Volume | Contents, in addition to one part cover | Pages | Final bytes |
| --- | --- | ---: | ---: |
| 1 | All 40 no-data pages, service index, attachments 1-4 | 54 | 37,787,032 |
| 2 | Attachments 5-8 | 13 | 37,769,354 |
| 3 | Attachments 9-12 | 13 | 37,769,363 |

Reopening the outputs confirmed all 77 source page labels appeared exactly once, in order, and every image page retained its image resource. The 54-page and 13-page volumes are nearly the same size: **page count is not a substitute for a byte limit**. The trial compared the first two approaches using already-rendered inputs. It did not measure incremental rollover, production resource use, antivirus or redaction-tool behaviour.

## What can go wrong with chunking and merging?

The risk is an **unconditional** final merge. Merging the three roughly 38 MB trial volumes back together would recreate the file OSAR needed split. A conditional merge avoids that cost for large reports while allowing small chunks to become one download.

| Issue | Consequence for this worker | How to handle it |
| --- | --- | --- |
| The merge can cross the limit in one step | In the trial, the text pages and four attachments fitted in 37.8 MB; adding the fifth produced 47.2 MB against a 40 MB cap. Waiting for the writer to report 40 MB is too late to keep that attachment whole. Counting source bytes isn't exact either: the new PDF writes its own resource tables, covers and closing data. | Keep the last fitting source range. Close and measure the candidate; if it is too big, put attachment 5 at the start of part 2. If a candidate hits a worker disk quota before it can close, discard that attempt and retry a smaller range, not the same merge. |
| Checking too often can make assembly slower than a single merge | If the worker rebuilds a volume after every page to get an exact size, 100 equal-sized pages can mean copying `1 + 2 + ... + 100 = 5,050` pages' worth of data. The input partials, last fitting file and new candidate can also occupy disk at the same time. | Estimate until near the target, then try meaningful ranges, starting at attachment boundaries. Rebuild only the open volume's range, never earlier verified volumes. Measure total bytes written and peak temporary disk, not just the size of the delivered PDFs. |
| Splitting the output doesn't split the input | [`PdfDocumentPdfRenderer`](../../src/main/kotlin/uk/gov/justice/digital/hmpps/subjectaccessrequestworker/services/attachments/PdfDocumentPdfRenderer.kt) reads an entire PDF attachment into a byte array. If that read exhausts heap, the volume writer never receives a page. Separately, even a successfully rendered attachment can contain one image page larger than the delivery cap. | Test one large attachment separately from many small ones. The former may need file-backed reading; the latter can roll between attachments. If one rendered page and required markings cannot fit, stop for OSAR review rather than repeatedly trying the same page. |
| A cut that is good for size can be bad for the reader | For example, MPA's attachment list and attachment 7's heading may be in part 1, while part 2 starts halfway through attachment 7. Conversely, insisting on one document per service creates standalone no-data files. | Preserve source order; prefer a service or attachment boundary rather than filling every last byte. If a cut must occur inside an attachment, label the continuation and record its source page range so a retry neither omits nor duplicates a page. |

There is also a delivery failure that a single PDF doesn't have: **part 1 can upload successfully while part 2 fails**. Part 1 is a valid file, but it is not a complete SAR. The worker needs to distinguish “part verified” from “report complete”; the API must not offer the set for download until every expected part is present.

## Boundary rules

1. **Pack consecutive services; don't start a new file merely because a service starts.** Keep a service whole if it fits in a fresh volume. Preserve the selected-service order and the original no-data pages, including for an all-no-data request. This needs no content classifier. Replacing those pages with a summary would be a separate disclosure decision: the normal HTML render response does not supply a data-held flag. Do not infer “no data” from page count, template text or render failure.
2. **For a service larger than a volume, prefer the end of an attachment, then a page boundary.** [`AttachmentsPdfService`](../../src/main/kotlin/uk/gov/justice/digital/hmpps/subjectaccessrequestworker/services/attachments/AttachmentsPdfService.kt) already starts each numbered attachment on a new page. Record its rendered page range there; currently only the aggregate attachments PDF is available at merge time. Keep MPA data before its attachments and preserve attachment-number order across volumes. If one attachment or the service HTML itself is too large, copy consecutive rendered pages; inline images stay on their pages.
3. **Enforce limits on what will actually be delivered.** A page cap is exact with iText page ranges once cover and continuation pages are counted. Use source sizes or iText's `PdfSplitter.splitBySize` only to estimate a cut: fonts and images may be shared within a file but copied into each volume. Close the candidate **with all final covers and labels**, measure its bytes, and reopen it for page and PDF object counts. If over a hard limit, move the cut earlier and rebuild from the partials. Never add up source object counts as a guarantee. Use object count as telemetry unless a consumer specifies a hard cap. If one content page plus required markings cannot fit, stop before publication and flag it for OSAR; do not silently omit, downsample or upload it oversized.

## Do we need continuation pages?

**Identify each volume, but don't insert a separator after every split by default.** Put the case reference, part number and required sensitivity marking on a part cover. When a service or attachment continues, identify it there, e.g. `MPA - attachment 7, continued from part 1`. Reserve “End of Subject Access Request Report” for the last volume. Distinguish volume page counts from a report-wide total, and keep internal-only contents and markings separate from pages intended for disclosure.

The existing cover generator already creates standalone PDFs. With incremental rollover, `n` is unknown when part 1 closes. Prefer `Part i` on the PDF and show the total in the published download list if OSAR agrees. If `Part i of n` is required on the PDF, stage the volumes, finalise covers one volume at a time once `n` is known, and repeat the hard-limit check before publication. Neither choice requires a master PDF.

## Scan as the report is generated

Assume report storage is private to SAR and the ClamAV image is available. Run [`clamd`](https://docs.clamav.net/manual/Usage/Scanning.html#clamd) as a worker sidecar with a local Unix socket and read-only access to the worker's staging files. Use persistent SAR-managed storage for retained reports; a pod's temporary volume is suitable for a scan handoff, not for the only copy of a completed report.

1. **Before rendering attachments:** stage each original attachment, including inline images, and require a clean scan before passing those bytes to the renderer. This protects the renderer at a different point from scanning the resulting PDF.
2. **At each volume boundary:** close the PDF with its final markings, verify its size, then scan that immutable file while the worker prepares the next volume. Bound the number of files waiting for a scan so a slow scanner cannot exhaust temporary disk. Record the result against the exact stored version; a cover edit, retry that changes the bytes, or a conditional merge creates a new file requiring a new scan.
3. **At publication:** release only the ordered set of versions with complete, clean scans. On detection, isolate the affected file, alert and hold the entire request. If the scanner is unavailable, times out, skips content or reaches a scan limit, leave the report unpublished. Retry transient failures; do not treat an incomplete scan as clean or fall back to releasing earlier volumes after a detection.

Set the byte cap within both OSAR's import limit and ClamAV's tested capacity. Check the scanner's file-size, expanded scan-size, recursion and time limits and configure limit events to be visible. A small PDF on disk can still exceed a scan limit during inspection. Keep signatures current and verify in the spike that a clean chunk, a detection, a limit event and an unavailable scanner all produce distinct outcomes.

## Delivery and rollout

Today [`DocumentStorageClient`](../../src/main/kotlin/uk/gov/justice/digital/hmpps/subjectaccessrequestworker/client/DocumentStorageClient.kt) uploads one PDF to Document API under the SAR UUID. The [SAR API](https://github.com/ministryofjustice/hmpps-subject-access-request-api/blob/6b214195a27be4e8db03d6a727db5d5850f8d697/src/main/kotlin/uk/gov/justice/digital/hmpps/subjectaccessrequestapi/services/SubjectAccessRequestService.kt#L318-L340) retrieves and deletes by that UUID. Under the proposed SAR-owned storage design, replace that lookup with a SAR-to-parts manifest and keep the existing single-download behaviour for old reports. Document API is not a required hop for new reports under this assumption.

- Keep the existing ID and download behaviour for one-part reports. For multiple parts, persist an ordered list of document IDs against the SAR and expose that list to the download UI. Authorise each download against its SAR; delete all associated documents on removal.
- Allocate stable part IDs before upload. Verify each upload, resume or reconcile partial uploads on retry (a `409` alone is not proof of success), and clean up abandoned parts on cancellation. Publish the list and mark the request complete only when every part is verified; retain the source cache until then.
- Agree the maximum **in bytes** with OSAR and the SAR storage and antivirus owners. The worker's existing `150MB` and `10,000`-object defaults are **alert thresholds**, not consumer limits. Confirm whether current or future redaction tools also need a page or object cap.
- Spike incremental rollover with an imposed per-file limit that a full synthetic report would exceed but an individual volume would fit. Verify part 1 closes before the final service renders, no whole-report intermediate is created, every final file fits the byte cap, and every source page appears exactly once in order. Include exact-threshold and one-page-overflow cases. Compare peak heap, temporary disk and elapsed time with the other approaches under the same resource limits.
- Before rollout, run representative text-heavy and MPA cases through the real scan and redaction workflow in an approved environment. Check an unchanged small report, all-no-data, an oversized attachment and an unsplittable page; interrupt a multipart upload and verify that no incomplete report is offered for download.
