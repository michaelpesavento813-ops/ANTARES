# Native capture and raw 3D mesh intake

Select a SUBJECT on the main screen. Open **Deep Scan/Mapping → Take scan photos or import a 3D mesh**. The four main workflows retain their independent entry points.

| Task | Workflow |
| --- | --- |
| Take reference photos | Open **Take scan photographs**. Capture straight ahead, then with the subject turned about 45° each way at the same distance. Review each full-size system camera capture before keeping it. Accepted captures enter the normal photo queue and can be chosen for mapping once imported. Explicitly confirm the intended region in each photograph before starting mapping. |
| Resume a capture | Open **Take scan photographs → Review unsaved photographs** if Android interrupted capture or import. Inspect the image before keeping it. A camera that returns no usable image requires a retake. |
| Import a 3D surface | Open **Import 3D mesh (OBJ or PLY)**, choose the original scanner file in Android Files and confirm the SUBJECT association. Open saved meshes from the same screen. ANTARES preserves the raw bytes and shows a bounded, rotatable wireframe. |
| Measure between two points | Rotate or zoom the wireframe, select two visible vertices and keep the distance under the SUBJECT. Touches too close to multiple candidates require a clearer view. The distance comes from the original XYZ coordinates, which are independent of the preview's display scale. |
| Export a distance | Open the saved distance and tap **Save As JSON** or **Save As CSV**. Android Files allows filename and destination selection and opens at the SUBJECT's preferred export directory when available. The file is read back for verification. After an interrupted write, the saved measurement remains available for export to a fresh destination. |
| Back up and restore | Use the existing SUBJECT Management menu. Versions 3 and 4 retain raw mesh files byte-for-byte. Version 4 also retains vertex pairs and reconstructs their distances from the checksum-verified source. Versions 1–3 remain readable. |

Supported surfaces are polygonal OBJ and version 1.0 ASCII or binary PLY in either byte order, with vertex and face elements. Imports are capped at 48 MiB, 750,000 vertices, 1,500,000 faces and 64 vertices per face. The viewer uses sampled edges to limit memory and drawing work. Material and texture files are outside this viewer's scope. Scanner point clouds require a mesh with faces for this import route.

The guided photographs feed the existing single-photo mapping workflow. Dense multi-view reconstruction remains open. The distance exports use unknown source units and explicitly report unverified calibration, physical validation and uncertainty. The Addendum 6X qualification limits still apply in full. The calibrated comparison path requires matched measurements, scale and frame provenance, independent ground truth and defensible uncertainty bounds. It retains the existing optional external evidence upload and comparator.

## Galaxy A14 acceptance script

Use the exact candidate APK and verify its checksum. Record the build ID and Android version on the SM-A146U. Camera, geometry and storage acceptance require physical hardware evidence.

1. With airplane mode enabled, create two test SUBJECTs. Under the first, capture and review all three views. Cancel one additional capture, then confirm the saved captures appear only in the first SUBJECT. Check the original-resolution bytes remain intact and map an explicitly confirmed region.
2. Force-stop after a capture and before keeping it, during import, and during a Save As operation. Reopen to review the draft or verify the import result. Retry interrupted exports to a fresh destination and check exact contents. Repeat across a device restart and with the system background restriction enabled.
3. Import small known OBJ and binary PLY fixtures and a representative large scanner mesh. Rotate, zoom, pick a known vertex pair, reopen it and use Save As to separate JSON and CSV locations. Repeat with a malformed/truncated mesh and under low storage. Verify source bytes remain unchanged and cross-SUBJECT access is prevented.
4. Back up and restore the mesh and measurement into a new SUBJECT. Compare raw file checksums and reopened distance values. Verify the app reports unknown units and unverified physical dimensions and uncertainty.
5. Record preview and import duration, memory pressure and response to low storage. Independently calibrated acquisition, matched ground truth and documented uncertainty must be reviewed before physical dimensional validation under Addendum 6X.
