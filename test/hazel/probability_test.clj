(ns hazel.probability-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.math.probability :as p]
            [hazel.math.numeric :as n]))

(deftest exact-combinatorics
  (is (= 1 (p/choose 0 0)))
  (is (= 0 (p/choose 2 3)))
  (is (= 10 (p/choose 5 2)))
  (is (= 100891344545564193334812497256N (p/choose 100 50)))
  (is (thrown? clojure.lang.ExceptionInfo (p/choose -1 2))))

(deftest known-laws
  (is (n/close? 0 (p/log-gamma 1)))
  (is (n/close? (Math/log 24) (p/log-gamma 5)))
  (is (= 1.0 (p/poisson-pmf 0 0)))
  (is (= 0.0 (p/poisson-pmf 1 0)))
  (is (n/close? 1.0 (n/sum (map #(p/poisson-pmf % 3) (range 50)))))
  (is (n/close? 1.0 (n/sum (map #(p/binomial-pmf % 20 0.3) (range 21)))))
  (is (= 1.0 (p/binomial-pmf 20 20 1)))
  (is (= 0.0 (p/binomial-pmf 1 20 0))))

(deftest explicit-truncation
  (doseq [mean [0 0.01 1 10 32 64] tolerance [1e-4 1e-8 1e-13]]
    (let [{:keys [weights tail-bound]} (p/poisson-window mean tolerance)
          actual (n/sum (map #(p/poisson-pmf % mean) (range (count weights) 200)))]
      (is (<= actual (+ tail-bound 1e-14)))
      (is (<= tail-bound tolerance))
      (is (< (abs (- 1.0 (+ actual (n/sum weights)))) 1e-12))))
  (is (thrown? clojure.lang.ExceptionInfo (p/poisson-window 100 1e-8)))
  (is (thrown? clojure.lang.ExceptionInfo (p/poisson-window 10 1e-15 2))))

(deftest distribution-diagnostics
  (is (n/close? (Math/log 2) (p/entropy [0.5 0.5])))
  (is (= ##Inf (p/kl-divergence [1 0] [0 1])))
  (is (= 0.0 (p/kl-divergence [0.2 0.8] [0.2 0.8])))
  (is (= 4.0 (p/effective-sample-size [1 1 1 1])))
  (let [[lo hi] (p/wilson-interval 50 100)]
    (is (< lo 0.5 hi)))
  (is (thrown? clojure.lang.ExceptionInfo (p/wilson-interval 0 0))))

(defn- permutations-of [xs]
  (if (empty? xs) [[]]
      (for [x xs tail (permutations-of (remove #{x} xs))]
        (cons x tail))))

(defn- direct-inversions [xs]
  (count (for [i (range (count xs)) j (range (inc i) (count xs))
               :when (> (nth xs i) (nth xs j))] true)))

(deftest exact-permutation-law
  (doseq [size (range 7)]
    (let [values (mapv direct-inversions (permutations-of (range size)))
          num (count values)
          mean (/ (reduce + values) num)
          variance (/ (reduce + (map #(* (- % mean) (- % mean)) values)) num)]
      (is (= {:mean mean :variance variance} (p/permutation-inversion-moments size)))
      (doseq [k (range -1 (+ 2 (quot (* size (dec size)) 2)))]
        (is (= (/ (count (filter #(>= % k) values)) num)
               (p/permutation-inversion-tail size k))))))
  (is (= 19/2688 (p/permutation-inversion-tail 8 24)))
  (is (= {:mean 14 :variance 49/3} (p/permutation-inversion-moments 8)))
  (is (= (/ 1N (reduce *' 1N (range 1 65)))
         (p/permutation-inversion-tail 64 2016)))
  (is (thrown? clojure.lang.ExceptionInfo (p/permutation-inversion-tail 65 1)))
  (is (thrown? clojure.lang.ExceptionInfo (p/permutation-inversion-tail 8 1.5)))
  (is (thrown? clojure.lang.ExceptionInfo (p/permutation-inversion-moments -1))))

(deftest normal-log-pdf-retains-finite-standardization
  (let [m Double/MAX_VALUE
        expected (- (* -0.5 (+ 4.0 (Math/log (* 2.0 Math/PI)))) (Math/log m))]
    (is (Double/isFinite (p/normal-log-pdf m (- m) m)))
    (is (< (abs (- expected (p/normal-log-pdf m (- m) m))) 1e-12))
    (is (< (abs (- expected (p/normal-log-pdf (- m) m m))) 1e-12))
    (is (= ##-Inf (p/normal-log-pdf m (- m) 1.0)))
    (is (n/close? (* -0.5 (Math/log (* 2.0 Math/PI)))
                  (p/normal-log-pdf 2.0 2.0 1.0)))))

(deftest exact-fixed-cardinality-moments
  ;; Independent enumeration of every labelled assignment (not iid draws).
  (doseq [n (range 1 6) k (range (inc n))
          a (range (bit-shift-left 1 n)) b (range (bit-shift-left 1 n))]
    (let [count-bits #(Long/bitCount (long %))
          assignments (filter #(= k (count-bits %)) (range (bit-shift-left 1 n)))
          pairs (mapv (fn [row] [(count-bits (bit-and row a))
                                 (count-bits (bit-and row b))]) assignments)
          d (count pairs) ma (/ (reduce + (map first pairs)) d)
          mb (/ (reduce + (map second pairs)) d)
          cov (/ (reduce + (map (fn [[x y]] (* (- x ma) (- y mb))) pairs)) d)
          va (/ (reduce + (map (fn [[x _]] (* (- x ma) (- x ma))) pairs)) d)
          vb (/ (reduce + (map (fn [[_ y]] (* (- y mb) (- y mb))) pairs)) d)]
      (is (= {:mean-a ma :mean-b mb :variance-a va :variance-b vb :covariance cov}
             (p/fixed-cardinality-subset-moments n k (count-bits a) (count-bits b)
                                                 (count-bits (bit-and a b)))))))
  (is (= -1/12 (:covariance (p/fixed-cardinality-subset-moments 4 2 3 3 2))))
  (is (thrown? clojure.lang.ExceptionInfo (p/fixed-cardinality-subset-moments 4 2 3 3 1)))
  (is (thrown? clojure.lang.ExceptionInfo (p/fixed-cardinality-subset-moments 0 0 0 0 0))))

(deftest wilson-interval-large-finite-z-retains-bounded-endpoints
  ;; Independent high-precision rationalized lower root. In particular,
  ;; interior successes have positive representable lower limits even
  ;; when z² itself overflows binary64.
  (doseq [n [1 10 100] k (range (inc n)) z [1e155 1e160 1e200 Double/MAX_VALUE]]
    (let [mc java.math.MathContext/DECIMAL128
          nd (bigdec n) kd (bigdec k)
          zd (java.math.BigDecimal. (double z))
          w2 (.divide (.multiply zd zd) nd mc)
          phat (.divide kd nd mc)
          qhat (.divide (bigdec (- n k)) nd mc)
          a (.add phat (.multiply w2 0.5M) mc)
          b (.sqrt (.multiply w2 (.add (.multiply phat qhat mc)
                                        (.multiply w2 0.25M) mc) mc) mc)
          expected (if (zero? k) 0.0
                       (.doubleValue (.divide (.multiply phat phat mc) (.add a b mc) mc)))
          [lo hi] (p/wilson-interval k n z)]
      (is (<= (abs (- lo expected)) (* 4.0 (Math/ulp expected)))
          (str "lower root n=" n " k=" k " z=" z " expected=" expected " got=" lo))
      (is (= 1.0 hi))))
  ;; Independent ordinary-scale direct formula; compare both branches.
  (doseq [n [1 5 10 100] k (range (inc n)) z [0.01 0.5 1.96 3.0 10.0]]
    (let [phat (/ k (double n)) z2 (* z z) d (+ 1 (/ z2 n))
          center (/ (+ phat (/ z2 (* 2 n))) d)
          radius (/ (* z (Math/sqrt (+ (/ (* phat (- 1 phat)) n)
                                      (/ z2 (* 4 n n))))) d)
          [lo hi] (p/wilson-interval k n z)]
      (is (< (abs (- lo (max 0.0 (- center radius)))) 1e-14))
      (is (< (abs (- hi (min 1.0 (+ center radius)))) 1e-14)))))

(deftest log-gamma-subnormal-arguments-use-recurrence
  ;; For z below 2^-52, the omitted log-gamma(1+z) correction is
  ;; smaller than binary64 precision at the magnitude of -log(z).
  (doseq [z [Double/MIN_VALUE (* 2.0 Double/MIN_VALUE)
             (* 3.0 Double/MIN_VALUE) Double/MIN_NORMAL 1e-300 1e-50]]
    (is (< (abs (+ (p/log-gamma z) (Math/log z))) 1e-12)))
  ;; Known gamma(1/4) and gamma(3/4) values, independent of recurrence.
  (is (< (abs (- (p/log-gamma 0.25) 1.2880225246980774)) 1e-13))
  (is (< (abs (- (p/log-gamma 0.75) 0.2032809514312954)) 1e-13))
  (doseq [z [0.001 0.01 0.1 0.25 0.49]]
    (is (< (abs (- (+ (p/log-gamma z) (Math/log z))
                  (p/log-gamma (+ z 1.0)))) 1e-13))))

(deftest finite-period-joint-probability-matches-literal-bernoulli-words
  (let [period? (fn [xs period]
                  (every? true? (map = xs (drop period xs))))
        direct (fn [length periods probability]
                 (reduce +'
                         0N
                         (for [mask (range (bit-shift-left 1 length))
                               :let [xs (mapv #(if (bit-test mask %) 1 0) (range length))]
                               :when (every? #(period? xs %) periods)]
                           (reduce *' 1N
                                   (map #(if (= % 1) probability (- 1 probability)) xs)))))]
    (doseq [length (range 1 9)
            a (range 1 (inc length)) b (range a (inc length))
            probability [0 1/3 1/2 1]]
      (is (= (direct length [a b] probability)
             (p/finite-period-joint-probability length [a b] probability))))
    (let [joint (p/finite-period-joint-probability 12 [1 2] 1/3)
          a (p/finite-period-joint-probability 12 [1] 1/3)
          b (p/finite-period-joint-probability 12 [2] 1/3)]
      (is (= a joint))
      (is (= 531441/4225 (/ joint (*' a b)))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (p/finite-period-joint-probability 3 [0] 1/3)))))

(deftest conditioned-prefix-maximum-law-matches-exhaustive-symbol-strings
  (doseq [length (range 0 11) endpoint (range (- length) (inc length) 2)]
    (let [literal (frequencies
                    (for [mask (range (bit-shift-left 1 length))
                          :let [xs (mapv #(if (bit-test mask %) 1 -1) (range length))]
                          :when (= (reduce + xs) endpoint)]
                      (apply max (reductions + 0 xs))))
          observed (p/conditioned-prefix-maximum-law length endpoint)]
      (is (= literal (:counts observed)))
      (is (= 1 (reduce +' (vals (:probabilities observed)))))
      (is (= (reduce + (vals literal)) (:total observed)))))
  (let [result (p/conditioned-prefix-maximum-law 16 0)]
    (is (= 12870 (:total result)))
    (is (= 1/9 (get-in result [:probabilities 0])))
    (is (= {0 1430, 1 3432, 2 3640, 3 2548, 4 1260, 5 440, 6 104, 7 15, 8 1}
           (:counts result))))
  (is (thrown? clojure.lang.ExceptionInfo (p/conditioned-prefix-maximum-law 4 1))))

(deftest conditional-fixed-subsets-agree-with-literal-permutations
  (doseq [size (range 9)]
    (let [groups (group-by count
                   (for [perm (permutations-of (range size))]
                     (set (keep-indexed (fn [i v] (when (= i v) i)) perm))))]
      (doseq [k (range (inc size)) r (range (inc size))]
        (let [population (get groups k)
              required (range r)
              expected (when (seq population)
                         (/ (count (filter #(every? % required) population))
                            (count population)))]
          (is (= expected (p/fixed-subset-given-fixed-count size k r)))))))
  (is (= 1/190 (p/fixed-subset-given-fixed-count 20 2 2)))
  (is (= 1 (p/fixed-subset-given-fixed-count 0 0 0)))
  (is (nil? (p/fixed-subset-given-fixed-count 8 7 0)))
  (is (thrown? clojure.lang.ExceptionInfo (p/fixed-subset-given-fixed-count 65 0 0))))

(deftest first-return-law-matches-literal-balanced-words
  (letfn [(paths [remaining balance]
            (if (zero? remaining)
              (if (zero? balance) [[]] [])
              (concat
                (map #(cons 1 %) (paths (dec remaining) (inc balance)))
                (when (pos? balance)
                  (map #(cons -1 %) (paths (dec remaining) (dec balance)))))))
          (peaks [xs] (count (filter #(= [1 -1] %) (partition 2 1 xs))))
          (first-return [xs]
            (quot (inc (first (keep-indexed (fn [i x] (when (zero? x) i))
                                             (rest (reductions + 0 xs))))) 2))]
    (doseq [size (range 1 9)]
      (let [groups (group-by peaks (paths (* 2 size) 0))]
        (doseq [k (range (inc size))]
          (let [population (get groups k)
                actual (p/dyck-first-return-given-peaks size k)]
            (if (seq population)
              (let [literal (frequencies (map first-return population))
                    counts (mapv #(get literal % 0) (range 1 (inc size)))]
                (is (= counts (:counts actual)))
                (is (= (count population) (:count actual)))
                (is (= (mapv #(/ % (count population)) counts) (:probabilities actual))))
              (is (nil? actual))))))))
  (let [hard (p/dyck-first-return-given-peaks 20 10)]
    (is (= 1551580888 (:count hard)))
    (is (= 9/38 (first (:probabilities hard))))
    (is (= 1 (reduce +' (:probabilities hard)))))
  (is (nil? (p/dyck-first-return-given-peaks 0 0)))
  (is (thrown? clojure.lang.ExceptionInfo (p/dyck-first-return-given-peaks 65 1))))

(deftest small-count-binomial-preserves-large-trial-probabilities
  (doseq [trials [1000000000000 1000000000000000 Long/MAX_VALUE]]
    (let [prob (/ 1.0 (double trials))
          expected-one (+ (Math/log (* (double trials) prob))
                          (* (dec trials) (Math/log1p (- prob))))
          expected-two (+ (Math/log (* 0.5 (* (double trials) prob) (* (double (dec trials)) prob)))
                          (* (- trials 2) (Math/log1p (- prob))))]
      (is (< (abs (- expected-one (p/binomial-log-pmf 1 trials prob))) 1e-10))
      (is (< (abs (- expected-two (p/binomial-log-pmf 2 trials prob))) 1e-10))
      (is (< (abs (- (* trials (Math/log1p (- prob))) (p/binomial-log-pmf 0 trials prob))) 1e-10))))
  (let [trials 1000000000000 prob (- 1.0 1e-12)
        expected (+ (Math/log (* (double trials) (- 1.0 prob))) (* (dec trials) (Math/log prob)))]
    (is (< (abs (- expected (p/binomial-log-pmf (dec trials) trials prob))) 1e-10))))

(deftest large-poisson-modal-log-probability-retains-finite-normalization
  (doseq [k [1000000000000 1000000000000000 Long/MAX_VALUE]]
    (let [mean (double k)
          expected (- (* -0.5 (+ (Math/log (* 2.0 Math/PI)) (Math/log mean)))
                      (/ 1.0 (* 12.0 mean)))
          actual (p/poisson-log-pmf k mean)]
      (is (Double/isFinite actual))
      (is (< (abs (- expected actual)) 1e-10))
      (is (pos? (p/poisson-pmf k mean)))))
  (let [k 1000000100000 mean 1e12
        delta (/ (- (double k) mean) mean)
        ;; For this short gap the independent Taylor expansion of
        ;; (1+t)log(1+t)-t preserves the deviance to <1e-15.
        deviance (* mean (+ (* 0.5 delta delta)
                            (/ (- (* delta delta delta)) 6.0)
                            (/ (* delta delta delta delta) 12.0)))
        expected (- (* -0.5 (+ (Math/log (* 2.0 Math/PI)) (Math/log (double k))))
                    (/ 1.0 (* 12.0 k)) deviance)]
    (is (< (abs (- expected (p/poisson-log-pmf k mean))) 1e-9))))


(deftest large-balanced-binomial-retains-modal-probability
  ;; Independent central-binomial Stirling expansion, with omitted
  ;; O(n^-3) term far below the tested binary64 error at these sizes.
  (doseq [trials [1000000000000 1000000000000000 (dec Long/MAX_VALUE)]]
    (let [mode (quot trials 2)
          expected (- (* -0.5 (Math/log (* Math/PI (/ (double trials) 2.0))))
                      (/ 1.0 (* 4.0 (double trials))))
          actual (p/binomial-log-pmf mode trials 0.5)]
      (is (Double/isFinite actual))
      (is (< (abs (- actual expected)) 1e-10))
      (is (pos? (p/binomial-pmf mode trials 0.5)))))
  (let [trials 1000000000000 mode (quot trials 2)
        offset 1000
        expected (+ (- (* -0.5 (Math/log (* Math/PI (/ trials 2.0))))
                       (/ 1.0 (* 4.0 trials)))
                    (n/sum (for [j (range 1 (inc offset))]
                             (Math/log1p (/ (- 1 (* 2 j)) (double (+ mode j)))))))]
    (is (< (abs (- expected (p/binomial-log-pmf (+ mode offset) trials 0.5))) 1e-10))
    (is (< (abs (- expected (p/binomial-log-pmf (- mode offset) trials 0.5))) 1e-10))))

(deftest wilson-degenerate-counts-have-exact-probability-endpoints
  (doseq [trials [1 5 10 13 25 100]
          z [1.959963984540054 1.0e-100 1.0e100]]
    (let [[lo-zero hi-zero] (p/wilson-interval 0 trials z)
          [lo-full hi-full] (p/wilson-interval trials trials z)]
      (is (= 0.0 lo-zero))
      (is (= 1.0 hi-full))
      (is (<= 0.0 hi-zero 1.0))
      (is (<= 0.0 lo-full 1.0))
      (is (<= (abs (- (+ hi-zero lo-full) 1.0)) 1.0e-15))))
  (is (pos? (second (p/wilson-interval 0 1 1.0e-100))))
  (is (pos? (first (p/wilson-interval 1 1 1.0e100)))))
