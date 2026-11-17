package org.junit;
import java.lang.annotation.*;
/** Minimal stand-in for JUnit 4 @Test, used ONLY by scripts/verify-pure.sh (see docs/VERIFICATION_REPORT.md). */
@Retention(RetentionPolicy.RUNTIME) @Target(ElementType.METHOD)
public @interface Test { }
