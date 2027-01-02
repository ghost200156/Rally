package cn.rally.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Applies a shared sliding window to requests with the same scope. Requires @ModelAttribute("uid"). */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    String scope();
    int windowMs();
    int perUser();
    int perIp();
    int global() default 1000;
}
