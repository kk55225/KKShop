package shop;

import io.netty.resolver.DefaultAddressResolverGroup;
import org.springframework.boot.*;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@SpringBootApplication
@EnableScheduling
public class Shop {
  public static void main(String[] args) {
    SpringApplication.run(Shop.class, args);
  }

  // A Compose restart can reassign the Redis IP. Use JVM DNS caching on reconnect
  // instead of keeping Docker's longer DNS TTL in the asynchronous resolver.
  @Bean
  ClientResourcesBuilderCustomizer redisServiceDiscovery() {
    return builder -> builder.addressResolverGroup(DefaultAddressResolverGroup.INSTANCE);
  }

  @Bean
  SecurityFilterChain web(HttpSecurity http) throws Exception {
    return http.csrf(c -> c.disable())
        .sessionManagement(m -> m.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(r -> r.anyRequest().permitAll())
        .headers(
            h ->
                h.contentSecurityPolicy(
                    p ->
                        p.policyDirectives(
                            "default-src 'self'; img-src 'self' data:; style-src 'self'"
                                + " 'unsafe-inline'; frame-ancestors 'none'; object-src 'none'")))
        .build();
  }

  @Bean
  org.springframework.security.core.userdetails.UserDetailsService noDefaultUser() {
    return name -> {
      throw new org.springframework.security.core.userdetails.UsernameNotFoundException(
          "No basic auth");
    };
  }
}
