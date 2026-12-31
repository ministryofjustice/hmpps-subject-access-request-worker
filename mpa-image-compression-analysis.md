# MPA image attachments in SAR PDFs: compression analysis and recommendation

**Recommendation:** Use JPEG quality 85 (Q85) at the **original resolution** as the candidate for large Managing Prisoner Applications (MPA) JPEGs. On the synthetic scan tested, it reduced the finished Subject Access Request (SAR) PDF from **4.51 MB to 0.91 MB (79.9%)**. Resizing as well saved a further **0.63 MB**, but made fine marks harder to distinguish. Do not resize by default.

**Decision status:** Recommended for quality review, not approved for production. No approved MPA JPEG over 3 MB was available. The measurements below are from synthetic data, not a forecast of savings or a finding that disclosure accuracy is unaffected across real cases. No production code or configuration was changed.

## What was investigated

Some MPA image attachments exceed 3 MB, although the average is reported to be lower. The question was not just whether an image file could be made smaller, but whether the **PDF delivered to the recipient** would be smaller and whether they could still read the same information, including when zooming in. The proposed change concerns only the report copy, not the upstream original.

Two distinctions affected the investigation:

- **Compression is not resizing.** Q85 is an encoder setting, not “85% of detail retained”. Encoding at Q85 can change pixel values even when the pixel dimensions stay the same. Resizing also removes pixels. “300 PPI” here means 300 image pixels per printed inch at the image's actual size in the PDF, not a change to its metadata.
- **Inline and standalone attachments use different renderers.** The standalone renderer fits images within 75% of the page. That rule does not determine the size of an inline MPA image; HTML layout does. The HTML renderer's production configuration uses embedded images, whereas dev and preprod are configured for S3-backed inline images. An implementation solely in the worker's S3 retriever would miss the embedded path.

## How was tested

The worker's MPA integration fixture contains the **same 37,489-byte JPEG (79 × 105 pixels) seven times**. It is useful for checking the report layout, but not for measuring an oversized image. We replaced one occurrence with a **synthetic 3720 × 5040 grayscale scan** containing small text, a faint pen stroke and fine vertical lines. The other six images remained as controls. The baseline JPEG was deliberately encoded at high quality (97, without encoder optimisation); an already-compressed source may offer much less saving.

We ran the same comparison on worker `main` at `a6c327c`, through the OpenHTMLtoPDF processor integration tests for **both** embedded HTML and S3-backed images (using a local S3 emulator). For each run we measured the PDF file part received by the mock Document API, excluding upload headers. We checked the image actually drawn, its dimensions, the six controls, and the rendered pages at 144 PPI. The normal integration assertion compares page count and text; on its own it would not detect a change inside a scanned image.

## Results: finished 12-page SAR report

Both image paths gave the same sizes and rendered output for each option. Savings are relative to the **unmodified report for the same source format**. The test image is on **page 5**.

| JPEG option | Image dimensions (px) | Attachment (bytes) | Finished PDF (bytes) | PDF saving vs. original |
|---|---:|---:|---:|---:|
| Original; no change | 3720 × 5040 | 4,456,506 | 4,514,485 | — |
| Lossless JPEG optimisation | 3720 × 5040 | 4,113,753 | 4,171,732 | 342,753 (7.6%) |
| **Q85, original resolution** | **3720 × 5040** | **849,699** | **907,676** | **3,606,809 (79.9%)** |
| Q85, resized to ~300 PPI | 2188 × 2965 | 222,149 | 280,126 | 4,234,359 (93.8%) |

The worker embedded each input JPEG byte-for-byte, so every byte saved on the JPEG was also saved in the finished PDF. The lossless option used `jpegtran -copy all -optimize`; decoded pixels, the sample's EXIF metadata and its resolution tags were unchanged. Running it again on the optimised JPEG saved **zero** more bytes. The two Q85 options were each encoded directly from the original JPEG using Pillow with encoder optimisation enabled; they were not successive re-encodes.

**PNG behaved differently.** Losslessly recompressing the same scan as a PNG reduced the input from **6,401,130 to 6,035,231 bytes (5.7%)**, but both inline reports were **4,576,854 bytes: zero PDF saving**. The renderer re-encoded the grayscale image; before and after had identical embedded samples and rendered pages. An earlier standalone PDF experiment *did* save 5.7% losslessly and 77.8% with resizing. That result applies to the standalone renderer, not to the MPA inline path.

## Effect on quality and accuracy

- **Lossless JPEG:** No decoded pixel changed. This is the tested option if exact pixel preservation is required; passing the original through is also valid.
- **Q85, original resolution:** The pixel grid and placement stayed the same, but **13,371,266 of 18,748,800** grayscale pixel values changed. A changed value does not necessarily mean a character became unreadable. In the fine-line sample, the dark-to-light range remained **170–254** on a 0–255 scale. This is evidence about one patch, not proof that all text or marks survive unchanged.
- **Q85 plus resizing:** The same fine-line patch narrowed to **209–242**: the dark strokes and light gaps became less distinct. The image occupied essentially the same space on the page, but zooming in could no longer reveal the original detail. For both lossy options, page 5 was the only page that differed when the before/after reports were rendered at 144 PPI.

## Other options considered

| Option | Evidence and decision |
|---|---|
| Fixed maximum edge, e.g. 2000 or 1600 px; lower JPEG quality | An exploratory image-only trial included Q85/Q75 and caps from 2000 down to 1200 px. For `large.jpg` (4220 × 6496), Q85 produced about 1304 KiB at original resolution, 243 KiB at a 2000 px cap, and 174 KiB at 1600 px. These were **attachment** sizes, not MPA report sizes. A fixed cap ignores the displayed size and the importance of small detail. Not recommended as the default. |
| Convert PNG to JPEG | The 4.47 MB `map.png` fixture became about 518 KiB as a full-resolution Q85 JPEG. This changes format and is lossy; it does not demonstrate a saving from lossless PNG compression. Text edges and transparency may be affected. Exclude from the JPEG proposal. |
| Change GIF, TIFF or other formats | Not evaluated end-to-end. Conversion can discard frames, pages or transparency. Leave unchanged. |
| Leave all originals unchanged | No size saving, but no new loss of detail. Use where lossy processing is not authorised, the content is unsuitable, or the derivative is not smaller. |

## Recommendation and acceptance criteria for follow-up

1. **Agree what must be preserved.** The SAR owner should confirm whether a lossy report copy is acceptable, including how to handle dates, orientation, location and other metadata. Do not assume the worker cache is an archive: it can be purged after report upload. If exact fidelity is required, use lossless optimisation or the original instead of Q85.
2. **Limit the change to eligible MPA JPEGs.** Produce the report copy once, from the original, at Q85 with no resampling. Use it only when smaller. Do not overwrite the source or silently omit an image on failure. Preserve orientation, colours and required metadata; guard against excessive decoded image size. Agree eligibility from the real size distribution: 3 MB was the reported outlier, not a tested production threshold.
3. **Prove it on both delivery paths.** Retain embedded and S3 integration coverage. Assert presence, dimensions and placement of the image in the **uploaded PDF**, not just report text or input byte size. Repeat the experiment with the intended production JPEG encoder: quality settings are not identical across encoders.
4. **Gate rollout on evidence.** With approved representative material, review photos, handwriting, faint marks and small text at page size and under zoom against the original. Record any mark readable before but not after as a failure. Compare final PDF sizes, processing time, peak memory and fallback counts. Until that review is possible, record **“synthetic feasibility demonstrated; real MPA quality and savings unverified.”**

## Evidence for the ticket

For visual review, attach `close-up.png`, `embedded-before.pdf`, `embedded-q85.pdf` and `embedded-q85-300ppi.pdf` from the generated `build/reports/mpa-lossy-experiment/` folder. The close-up shows the same area at equal magnification; the PDFs show the recipient's view on page 5. The corresponding S3 PDFs and exact byte measurements are in the same folder. Lossless JPEG and inline PNG measurements are in `build/reports/mpa-jpeg-experiment/` and `build/reports/mpa-inline-experiment/` respectively. These are local experiment outputs, not Jira attachments until uploaded.

Code references at the tested revisions: [worker embedded-path integration test](https://github.com/ministryofjustice/hmpps-subject-access-request-worker/blob/a6c327c46d4f59d0c893350e362015eb9e22e0ab/src/test/kotlin/uk/gov/justice/digital/hmpps/subjectaccessrequestworker/integration/SubjectAccessRequestProcessorOpenHtmlIntTest.kt), [worker S3-path integration test](https://github.com/ministryofjustice/hmpps-subject-access-request-worker/blob/a6c327c46d4f59d0c893350e362015eb9e22e0ab/src/test/kotlin/uk/gov/justice/digital/hmpps/subjectaccessrequestworker/integration/inlineAttachments/OpenHtmlToPdfInlineAttachmentsS3UrlResolverIntTest.kt), [HTML renderer S3 image handling](https://github.com/ministryofjustice/hmpps-subject-access-request-html-renderer/blob/5b280e773c490e928c30fc0610741cd5c4e474c3/src/main/kotlin/uk/gov/justice/digital/hmpps/subjectaccessrequesthtmlrenderer/template/attachments/S3InlineAttachmentRenderer.kt).
