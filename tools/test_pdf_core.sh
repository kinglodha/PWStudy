#!/usr/bin/env bash
set -eu
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
pkg=com/study/pwjarvis
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$classes" \
    app/src/main/java/$pkg/{PdfNameRules,PdfCatalog,PdfIndex,PdfPagePlan,PdfSelection}.java \
    app/src/test/java/$pkg/{PdfNameRules,PdfCatalog,PdfIndex,PdfPagePlan}Regression.java
for test in PdfNameRules PdfCatalog PdfIndex PdfPagePlan; do
    java -cp "$classes" "com.study.pwjarvis.${test}Regression"
done
