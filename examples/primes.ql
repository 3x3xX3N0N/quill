# Primality by trial division — recursion instead of loops.

fun has_divisor(n, d) =
  if d * d > n then 0
  else if mod(n, d) == 0 then 1
  else has_divisor(n, d + 1)

fun is_prime(n) =
  if n < 2 then 0
  else 1 - has_divisor(n, 2)

# Count primes up to n
fun count_primes(n) =
  if n < 2 then 0
  else count_primes(n - 1) + is_prime(n)

# The k-th prime (1-indexed)
fun next_prime(n) = if is_prime(n + 1) == 1 then n + 1 else next_prime(n + 1)
fun nth_prime(k) = if k <= 0 then 1 else next_prime(nth_prime(k - 1))

print is_prime(97)        # 1
print is_prime(1)         # 0
print count_primes(100)   # 25
print nth_prime(10)       # 29
print nth_prime(50)       # 229
print 97 |> is_prime      # pipelines work with user functions too
