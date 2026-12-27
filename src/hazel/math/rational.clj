(ns hazel.math.rational
  "Exact nonnegative rational bounds used by the small-model certificate path."
  (:require [hazel.math.numeric :as n]))

(defn exact! [label x]
  (when-not (or (integer? x) (ratio? x))
    (n/fail "Certificate arithmetic requires integers or ratios, not floating decimals" {:field label :value x}))
  x)

(defn nonnegative! [label x]
  (exact! label x)
  (when (neg? x) (n/fail "Expected nonnegative rational" {:field label :value x})) x)

(defn sum [xs] (reduce +' 0N xs))
(defn dot [xs ys] (n/same-size! xs ys) (sum (map *' xs ys)))

(defn ceiling [x]
  (nonnegative! :ceiling x)
  (if (ratio? x) (quot (+' (numerator x) (dec (denominator x))) (denominator x)) x))

(defn exp-enclosure
  "Enclose exp(x) for rational 0<=x<=1. After term K, ratios are <=x/(K+2).
  The omitted positive series is at most next-term/(1-ratio)."
  [x order]
  (nonnegative! :exponent x)
  (n/natural! :order order)
  (when-not (and (<= x 1) (<= 2 order 100))
    (n/fail "Rational exponential requires x<=1 and order 2..100" {}))
  (loop [k 0 term 1N total 1N]
    (if (= k order)
      (let [next (/ (*' term x) (inc k)) ratio (/ x (+ k 2)) tail (/ next (- 1 ratio))]
        {:lower total :upper (+' total tail) :tail tail})
      (let [next (/ (*' term x) (inc k))]
        (recur (inc k) next (+' total next))))))

(defn exp-negative-lower [x order]
  (/ 1 (:upper (exp-enclosure x order))))

(defn coefficients [x order]
  (loop [k 0 term 1N terms [1N]]
    (if (= k order) terms
        (let [next (/ (*' term x) (inc k))]
          (recur (inc k) next (conj terms next))))))


(defn- positive-gcd [a b]
  (if (zero? b) a (recur b (mod a b))))

(defn rational-gap-spectrum
  "Exact gap histogram of reduced fractions in [0,1] with denominator <= n.
   Each ordered coprime pair b,d with b+d>n occurs exactly once; its
   gap is 1/(b*d). No fraction list or sorting is needed."
  [n]
  (when-not (and (integer? n) (<= 1 n 256))
    (n/fail "Expected integer denominator bound 1..256" {:bound n}))
  (reduce (fn [hist [b d]]
            (update hist (/ 1 (*' b d)) (fnil inc 0)))
          (sorted-map)
          (for [b (range 1 (inc n)) d (range (inc (- n b)) (inc n))
                :when (= 1 (positive-gcd b d))]
            [b d])))
