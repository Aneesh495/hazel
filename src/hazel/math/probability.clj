(ns hazel.math.probability
  "Probability laws and explicit upper bounds for truncated Poisson sums."
  (:require [hazel.math.numeric :as n]
            [hazel.math.graph :as graph]))

(defn choose
  "Exact combinatorial factor. Counts below the reaction order have zero hazard."
  [population order]
  (n/natural! :population population) (n/natural! :order order)
  (if (> order population) 0N
      (let [k (min order (- population order))]
        (loop [i 1 result 1N]
          (if (> i k) result
              (recur (inc i) (quot (*' result (+ (- population k) i)) i)))))))

(def ^:private lanczos
  [676.5203681218851 -1259.1392167224028 771.32342877765313
   -176.61502916214059 12.507343278686905 -0.13857109526572012
   9.9843695780195716e-6 1.5056327351493116e-7])

(defn log-gamma [z]
  (let [z (n/positive! :gamma-argument z)]
    (if (< z 0.5)
      ;; Gamma(z+1)=z*Gamma(z). This recurrence avoids rounding
      ;; sin(pi*z) in the subnormal range before taking its logarithm.
      (- (log-gamma (+ 1.0 z)) (Math/log z))
      (let [z (- z 1.0)
            x (+ 0.99999999999980993
                 (n/sum (map-indexed (fn [i c] (/ c (+ z i 1.0))) lanczos)))
            t (+ z 7.5)]
        (+ (* 0.5 (Math/log (* 2.0 Math/PI)))
           (* (+ z 0.5) (Math/log t)) (- t) (Math/log x))))))

(defn log-factorial [k]
  (n/natural! :count k)
  (log-gamma (inc' k)))

(defn- poisson-near-mode-log-pmf [k mean]
  ;; Stable deviance d(k, mean) = k*log(k/mean)+mean-k. In the
  ;; near-modal region the atanh series avoids subtracting equal large
  ;; log-gamma terms. Stirling's first two corrections are sufficient
  ;; at the cutoff of 1024.
  (let [k (double k)
        delta (- k mean)
        v (/ delta (+ k mean))
        square (* v v)
        deviance (loop [j 1 sum (* delta v) term (* 2.0 k v)]
                   (let [next-term (* term square)
                         next-sum (+ sum (/ next-term (+ (* 2.0 j) 1.0)))]
                     (if (or (= next-sum sum) (>= j 100))
                       next-sum
                       (recur (inc j) next-sum next-term))))
        inv (/ 1.0 k)
        correction (- (/ inv 12.0) (/ (* inv inv inv) 360.0))]
    (- (* -0.5 (+ (Math/log (* 2.0 Math/PI)) (Math/log k)))
       correction deviance)))

(defn poisson-log-pmf [k mean]
  (n/natural! :count k)
  (let [mean (n/nonnegative! :mean mean)
        kd (double k)
        total (+ kd mean)]
    (cond (zero? mean) (if (zero? k) 0.0 ##-Inf)
          (and (>= k 1024) (Double/isFinite total)
               (< (abs (- kd mean)) (* 0.1 total)))
          (poisson-near-mode-log-pmf k mean)
          :else (- (* k (Math/log mean)) mean (log-factorial k)))))

(defn poisson-pmf [k mean] (Math/exp (poisson-log-pmf k mean)))

(defn- log-binomial-coefficient [trials k]
  ;; For small selected or excluded counts, the difference of three
  ;; enormous log-factorials loses the whole log coefficient.
  (let [m (min k (- trials k))]
    (if (<= m 1024)
      (n/sum (map (fn [i] (Math/log (/ (double (+ (- trials m) i)) (double i))))
                  (range 1 (inc m))))
      (- (log-factorial trials) (log-factorial k) (log-factorial (- trials k))))))

(defn- near-binomial-deviance [x mean]
  ;; The same atanh expansion as the near-mode Poisson expression:
  ;; x*log(x/mean)+mean-x without subtracting two large close terms.
  (let [delta (- x mean)
        v (/ delta (+ x mean))
        square (* v v)]
    (loop [j 1 sum (* delta v) term (* 2.0 x v)]
      (let [next-term (* term square)
            next-sum (+ sum (/ next-term (+ (* 2.0 j) 1.0)))]
        (if (or (= next-sum sum) (>= j 100))
          next-sum
          (recur (inc j) next-sum next-term))))))

(defn- stirling-correction [x]
  (let [inv (/ 1.0 x)]
    (- (/ inv 12.0) (/ (* inv inv inv) 360.0))))

(defn- near-binomial-log-pmf [k n p]
  (let [left (double k) right (double (- n k)) nd (double n)
        mean (* nd p) complement (* nd (- 1.0 p))]
    (when (and (>= left 1024.0) (>= right 1024.0)
               (< (abs (- left mean)) (* 0.1 (+ left mean)))
               (< (abs (- right complement)) (* 0.1 (+ right complement))))
      (- (+ (* -0.5 (+ (Math/log (* 2.0 Math/PI))
                       (Math/log left) (Math/log (/ right nd))))
            (stirling-correction nd))
         (stirling-correction left) (stirling-correction right)
         (near-binomial-deviance left mean)
         (near-binomial-deviance right complement)))))

(defn binomial-log-pmf [k trials probability]
  (n/natural! :trials trials) (n/natural! :count k)
  (let [p (n/clamp-probability probability)]
    (cond (> k trials) ##-Inf
          (zero? p) (if (zero? k) 0.0 ##-Inf)
          (= p 1.0) (if (= k trials) 0.0 ##-Inf)
          :else (or (near-binomial-log-pmf k trials p)
                    (+ (log-binomial-coefficient trials k)
                       (* k (Math/log p)) (* (- trials k) (Math/log1p (- p))))))))

(defn binomial-pmf [k trials probability]
  (Math/exp (binomial-log-pmf k trials probability)))

(defn normal-log-pdf [x mean sigma]
  (n/finite! :observation x) (n/finite! :mean mean)
  (let [sigma (n/positive! :sigma sigma)
        delta (- (double x) (double mean))
        ;; Opposite-sign finite observations can overflow before scaling.
        z (if (Double/isFinite delta) (/ delta sigma)
              (- (/ (double x) sigma) (/ (double mean) sigma)))]
    (- (* -0.5 (+ (* z z) (Math/log (* 2.0 Math/PI)))) (Math/log sigma))))

(defn poisson-window
  "Weights P(N=k), 0 <= k <= K and a geometric upper bound on P(N>K).

  With next weight w and r=lambda/(K+2)<1, all following ratios are <=r,
  so the tail is bounded by w/(1-r). This bounds analytic series truncation;
  it is not an outward-rounded interval proof. Large means must be chunked."
  ([mean tolerance] (poisson-window mean tolerance 10000))
  ([mean tolerance max-terms]
   (let [mean (n/nonnegative! :poisson-mean mean)
         tolerance (n/tolerance! tolerance)]
     (n/natural! :max-terms max-terms)
     (when (> mean 64.0)
       (n/fail "Poisson window requires mean <=64; split the time interval" {:mean mean}))
     (loop [k 0 w (Math/exp (- mean)) weights []]
       (when (>= k max-terms)
         (n/fail "Poisson term budget exhausted" {:max-terms max-terms :mean mean}))
       (let [weights (conj weights w)
             next-weight (* w (/ mean (inc k)))
             ratio (/ mean (+ k 2.0))
             tail (if (< ratio 1.0) (/ next-weight (- 1.0 ratio)) ##Inf)]
         (if (<= tail tolerance)
           {:weights weights :tail-bound tail :terms (count weights)
            :weight-sum (n/sum weights) :mean mean}
           (recur (inc k) next-weight weights)))))))

(defn entropy [p]
  (n/probability-vector! p true)
  (- (n/sum (for [x p :when (pos? x)] (* x (Math/log x))))))

(defn kl-divergence [p q]
  (n/same-size! p q) (n/probability-vector! p) (n/probability-vector! q)
  (if (some true? (map #(and (pos? %1) (zero? %2)) p q)) ##Inf
      (n/sum (map (fn [a b]
                    (if (zero? a) 0.0
                        (let [a (double a) b (double b)
                              relative (/ (- a b) b)
                              log-ratio (if (<= (abs relative) 0.5)
                                          (Math/log1p relative)
                                          (- (Math/log a) (Math/log b)))]
                          (* a log-ratio)))) p q))))

(defn total-variation [p q] (* 0.5 (n/distance p q)))

(defn effective-sample-size [weights]
  (let [p (:probabilities (n/normalize weights))]
    (/ 1.0 (n/dot p p))))

(defn wilson-interval
  "Binomial interval, default 95 percent. Descriptive, not a deterministic bound."
  ([successes trials] (wilson-interval successes trials 1.959963984540054))
  ([successes trials z]
   (n/natural! :successes successes) (n/natural! :trials trials)
   (n/positive! :z z)
   (when (or (zero? trials) (> successes trials))
     (n/fail "Invalid binomial observations" {:successes successes :trials trials}))
   (let [p (/ successes (double trials))
         w (/ z (Math/sqrt (double trials)))
         ;; Normalize by z/sqrt(n), and by its reciprocal when large.
         ;; This avoids both an overflowing z^2 and infinity/infinity.
         [center radius] (if (<= w 1.0)
                           (let [w2 (* w w) d (+ 1.0 w2)]
                             [(/ (+ p (* 0.5 w2)) d)
                              (/ (* w (Math/sqrt (+ (* p (- 1.0 p)) (* 0.25 w2)))) d)])
                           (let [v (/ 1.0 w) v2 (* v v) d (+ 1.0 v2)]
                             [(/ (+ 0.5 (* p v2)) d)
                              (/ (Math/sqrt (+ 0.25 (* p (- 1.0 p) v2))) d)]))]
     ;; At deterministic sample endpoints the two rounded terms can cancel
     ;; the entire positive bound or leave an upper bound strictly below one.
     ;; Evaluate the simplified expression in the already scaled coordinate.
     (cond
       (zero? successes)
       [0.0 (if (<= w 1.0)
              (let [w2 (* w w)] (/ w2 (+ 1.0 w2)))
              (let [v (/ 1.0 w)] (/ 1.0 (+ 1.0 (* v v)))))]
       (= successes trials)
       [(if (<= w 1.0)
          (/ 1.0 (+ 1.0 (* w w)))
          (let [v (/ 1.0 w) v2 (* v v)] (/ v2 (+ 1.0 v2)))) 1.0]
       :else [(max 0.0 (- center radius)) (min 1.0 (+ center radius))]))))

(defn permutation-inversion-tail
  "Exact upper tail for inversions of a uniform permutation of distinct labels.
   A bounded integer DP uses the independent insertion ranks, not independent
   pairs. This is a finite combinatorial law, not an empirical prediction."
  [size threshold]
  (when-not (and (integer? size) (<= 0 size 64) (integer? threshold))
    (throw (ex-info "Expected permutation size 0..64 and integer threshold"
                    {:size size :threshold threshold})))
  (let [maximum (quot (* size (dec size)) 2)]
    (cond
      (<= threshold 0) 1N
      (> threshold maximum) 0N
      :else
      ;; Reversal gives the same histogram reflected about maximum / 2.
      (let [limit (- maximum threshold)
            counts (reduce
                    (fn [previous width]
                      (let [end (min limit (+ (dec (count previous)) (dec width)))]
                        (loop [k 0 window 0N output []]
                          (if (> k end) output
                              (let [next-window (-' (+' window (get previous k 0N))
                                                    (get previous (- k width) 0N))]
                                (recur (inc k) next-window (conj output next-window)))))))
                    [1N] (range 1 (inc size)))]
        (/ (reduce +' counts) (reduce *' 1N (range 1 (inc size))))))))

(defn permutation-inversion-moments
  "Exact mean and variance of inversions under a uniform permutation.
   Each insertion contributes an independent uniform integer 0..i-1."
  [size]
  (when-not (and (integer? size) (not (neg? size)))
    (throw (ex-info "Expected nonnegative integer size" {:size size})))
  {:mean (/ (*' size (dec size)) 4)
   :variance (/ (*' size (dec size) (+' (*' 2 size) 5)) 72)})

(defn fixed-cardinality-subset-moments
  "Exact moments for sums over two abstract labelled subsets A and B in a
   uniformly chosen binary vector of length n with exactly k ones.
   Sizes a,b and intersection c determine the law's first two moments.
   These are finite algebraic counts, not an empirical prediction."
  [n k a b c]
  (when-not (and (every? integer? [n k a b c]) (<= 1 n)
                 (<= 0 k n) (<= 0 a n) (<= 0 b n)
                 (<= (max 0 (- (+' a b) n)) c (min a b)))
    (throw (ex-info "Invalid finite subset sizes" {:n n :k k :a a :b b :c c})))
  (let [factor (if (= n 1) 0N (/ (*' k (- n k)) (*' n n (dec n))))
        cov (fn [x y z] (*' factor (-' (*' n z) (*' x y))))]
    {:mean-a (/ (*' k a) n) :mean-b (/ (*' k b) n)
     :variance-a (cov a a a) :variance-b (cov b b b)
     :covariance (cov a b c)}))

(defn finite-period-joint-probability
  "Exact joint probability of finite equality periods in a synthetic iid
   Bernoulli sequence. Components, not individual period events, factor."
  [length periods probability]
  (when-not (and (integer? length) (<= 1 length 4096)
                 (sequential? periods) (seq periods)
                 (every? #(and (integer? %) (<= 1 % length)) periods)
                 (rational? probability) (<= 0 probability 1))
    (throw (ex-info "Invalid finite period probability model" {})))
  (let [rows (reduce (fn [g period]
                       (reduce (fn [m i]
                                 (-> m
                                     (update i conj (+ i period))
                                     (update (+ i period) conj i)))
                               g (range (- length period))))
                     (zipmap (range length) (repeat #{}))
                     (distinct periods))
        power (fn [x k] (reduce *' 1N (repeat k x)))
        sizes (map count (graph/weak-components rows))]
    (reduce *' 1N
            (map (fn [k] (+' (power probability k)
                             (power (- 1 probability) k)))
                 sizes))))

(defn conditioned-prefix-maximum-law
  "Exact distribution of the maximum prefix sum (including zero) of an
   abstract fair +/-1 symbol string, conditional on its terminal sum.
   Counts use integer dynamic programming; probabilities are rational."
  [length endpoint]
  (when-not (and (integer? length) (<= 0 length 128)
                 (integer? endpoint) (<= (- length) endpoint length)
                 (even? (+ length endpoint)))
    (throw (ex-info "Invalid finite symbol-string endpoint" {})))
  (let [states (loop [remaining length current {[0 0] 1N}]
                 (if (zero? remaining) current
                     (recur (dec remaining)
                            (reduce-kv (fn [next [balance maximum] mass]
                                         (reduce (fn [out symbol]
                                                   (let [value (+ balance symbol)]
                                                     (update out [value (max maximum value)]
                                                             (fnil +' 0N) mass)))
                                                 next [-1 1]))
                                       {} current))))
        counts (into (sorted-map)
                     (for [[[balance maximum] mass] states :when (= balance endpoint)]
                       [maximum mass]))
        total (reduce +' 0N (vals counts))]
    {:total total
     :counts counts
     :probabilities (into (sorted-map) (map (fn [[h mass]] [h (/ mass total)]) counts))
     :expected-maximum (/ (reduce +' 0N (map (fn [[h mass]] (*' h mass)) counts)) total)}))

(defn fixed-subset-given-fixed-count
  "Exact probability that r specified different labels are fixed, conditional
   on exactly k fixed points in a uniformly random finite permutation.
   An impossible conditioning event (k = size-1) has no probability."
  [size k r]
  (when-not (and (integer? size) (<= 0 size 64)
                 (integer? k) (<= 0 k size)
                 (integer? r) (<= 0 r size))
    (throw (ex-info "Invalid finite fixed-point conditioning" {})))
  (cond (= k (dec size)) nil
        (> r k) 0N
        :else (/ (choose (- size r) (- k r)) (choose size k))))

(defn- narayana [size peaks]
  (cond
    (zero? size) (if (zero? peaks) 1N 0N)
    (not (<= 1 peaks size)) 0N
    :else (quot (*' (choose size peaks) (choose size (dec peaks))) size)))

(defn dyck-first-return-given-peaks
  "Exact distribution of the first return semilength, conditional on a
   prescribed number of peaks in a finite nonnegative balanced word.
   No first return for the empty word or an impossible conditioning event."
  [size peaks]
  (when-not (and (integer? size) (<= 0 size 64)
                 (integer? peaks) (<= 0 peaks size))
    (throw (ex-info "Invalid finite balanced-word parameters" {})))
  (when (and (pos? size) (pos? peaks))
    (let [mass (narayana size peaks)
          counts (mapv (fn [j]
                         (if (= j 1)
                           (narayana (dec size) (dec peaks))
                           (reduce +' 0N
                             (for [a (range (inc peaks))]
                               (*' (narayana (dec j) a)
                                   (narayana (- size j) (- peaks a)))))))
                       (range 1 (inc size)))]
      {:count mass :counts counts :probabilities (mapv #(/ % mass) counts)})))
